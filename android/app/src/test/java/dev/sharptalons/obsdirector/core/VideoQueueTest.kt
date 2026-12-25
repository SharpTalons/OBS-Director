package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The video queue as the PC app takes it, and what the phone may send. */
class VideoQueueTest {
    private fun job(id: String, state: String = "waiting", created: Long = 0, whenToMake: String = "now", kind: String = "", order: Int? = null,
                    clip: String = id, sig: String = "s", progress: Double = 0.0) =
        VideoJob(id, "a.mkv", clip, 1, id, "Ama", sig, state, progress, whenToMake, "", "", created, kind, order)

    @Test fun thoseAheadAsTheEngineTakesThem() {
        val jobs = listOf(job("run", "cutting", 5), job("b", created = 20), job("a", created = 10), job("p", "paused", 1), job("d", "done", 0),
            job("after", created = 2, whenToMake = "after"), job("copy", created = 15, kind = "phone"))
        // the running one, then the oldest first; paused and finished ones are passed over, copies for a phone take their turn too
        assertEquals(1, VideoQueue.ahead(jobs[5], jobs, live = false))
        assertEquals(2, VideoQueue.ahead(jobs[2], jobs, live = false))
        assertEquals(4, VideoQueue.ahead(jobs[1], jobs, live = false))
        // during the service the ones for after it are passed over
        assertEquals(1, VideoQueue.ahead(jobs[2], jobs, live = true))
        // moved by hand at the PC: those go first, in that order
        val moved = listOf(job("x", created = 1), job("y", created = 2, order = 1), job("z", created = 3, order = 0))
        assertEquals(listOf(2, 1, 0), moved.map { VideoQueue.ahead(it, moved, false) })
    }

    @Test fun thePlaceInWords() {
        assertEquals("next", VideoQueue.place(0)); assertEquals("next", VideoQueue.place(1))
        assertEquals("3rd", VideoQueue.place(2)); assertEquals("4th", VideoQueue.place(3)); assertEquals("11th", VideoQueue.place(10))
        assertEquals("21st", VideoQueue.place(20)); assertEquals("22nd", VideoQueue.place(21)); assertEquals("23rd", VideoQueue.place(22))
    }

    @Test fun thePillSaysWhereAWaitingVideoStands() {
        val jobs = listOf(job("run", "cutting", 1), job("a", created = 2), job("b", created = 3), job("l", created = 4, whenToMake = "after"))
        assertEquals("In the queue · next", VideoQueue.words(jobs[1], jobs, live = false, held = false))
        assertEquals("In the queue · 3rd", VideoQueue.words(jobs[2], jobs, live = false, held = false))
        assertEquals("In the queue · after the service", VideoQueue.words(jobs[3], jobs, live = true, held = false))
        assertEquals("In the queue · 4th", VideoQueue.words(jobs[3], jobs, live = false, held = false))
        assertEquals("In the queue · paused", VideoQueue.words(jobs[1], jobs, live = false, held = true))
        assertEquals("In the queue · paused", VideoQueue.words(job("p", "paused"), jobs, live = false, held = false))
    }

    @Test fun theLineOverRecordings() {
        assertEquals("1 extracting 45% · 2 waiting", VideoQueue.summary(listOf(job("r", "cutting", progress = 0.456), job("a"), job("b", "paused"), job("d", "done"), job("c", kind = "phone"))))
        assertEquals("2 waiting", VideoQueue.summary(listOf(job("a"), job("b"))))
        assertNull(VideoQueue.summary(listOf(job("d", "done"), job("f", "failed"), job("c", "cancelled"))))
    }

    @Test fun theFingerprintIsThePluginsOwn() {
        val c = Clip("c", 10_000, 70_000, note = " Testimony ", skips = listOf(Skip(20_000, 30_000), Skip(25_000, 35_000)))
        assertEquals("9c4dae60076c", VideoQueue.signature(c))
        assertEquals("fc00daabc9a9", VideoQueue.signature(Clip("p", 1000, 9000)))
    }

    @Test fun theJobThatStandsForAClipAsItIsNow() {
        // a job's signature is its cut and its own title; the job's title here is its id
        fun of(id: String, state: String = "waiting", created: Long = 0, kind: String = "") = job(id, state, created, kind = kind, clip = "c", sig = VideoQueue.signature("1,9,", id))
        val jobs = listOf(of("old", "done", 1), of("w", created = 2), of("piece", created = 3, kind = "piece"))
        assertEquals("w", VideoQueue.active(jobs, "a.mkv", "c", "1,9,")?.id)
        assertNull("the clip changed since", VideoQueue.active(jobs, "a.mkv", "c", "1,8,"))
        assertNull(VideoQueue.active(jobs, "b.mkv", "c", "1,9,"))
        for (state in listOf("waiting", "paused", "cutting", "checking")) assertTrue(state, VideoQueue.active(listOf(of("j", state)), "a.mkv", "c", "1,9,") != null)
        for (state in listOf("done", "failed", "cancelled", "missing")) assertNull(state, VideoQueue.active(listOf(of("j", state)), "a.mkv", "c", "1,9,"))
        assertFalse(VideoQueue.started(job("j", "waiting"))); assertTrue(VideoQueue.started(job("j", "paused", progress = 0.3))); assertTrue(VideoQueue.started(job("j", "cutting")))
    }
}
