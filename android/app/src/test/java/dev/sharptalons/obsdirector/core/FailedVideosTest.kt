package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FailedVideosTest {
    private fun job(id: String, state: String = "failed", by: String = "Me", kind: String = "", clip: String = "c$id",
                    created: Long = 1, title: String = "", error: String = "", code: String = "", reason: String = "") =
        VideoJob(id, "service.mkv", clip, 3, title, by, "", state, 0.0, "now", "", error, created, kind, errorCode = code, reason = reason)

    /** A phone that has run this version before. */
    private fun phone() = FailedVideos(emptyMap())
    private fun FailedVideos.say(vararg jobs: VideoJob, controller: Boolean = false) = look(jobs.toList(), "Me", controller).say?.jobs?.map { it.id }

    @Test fun `the one who asked hears once`() {
        val p = phone()
        assertNull(p.say(job("1", "cutting")))
        assertEquals(listOf("1"), p.say(job("1")))
        assertNull(p.say(job("1")))
    }

    @Test fun `missing counts, waiting paused and cancelled don't`() {
        assertEquals(listOf("1"), phone().say(job("1", "missing")))
        for (state in listOf("waiting", "paused", "cancelled", "cutting", "checking", "done")) assertNull(state, phone().say(job("1", state)))
    }

    @Test fun `only a clip's own video`() {
        assertNull(phone().say(job("1", kind = "phone"), job("2", kind = "piece")))
    }

    @Test fun `someone else's is for the controller only`() {
        assertNull(phone().say(job("1", by = "Ann")))
        assertEquals(listOf("1"), phone().say(job("1", by = "Ann"), controller = true))
    }

    @Test fun `becoming controller brings no old news`() {
        val p = phone()
        p.say(job("1", by = "Ann"))
        assertNull(p.say(job("1", by = "Ann"), controller = true))
    }

    @Test fun `the first time, failures already there are known`() {
        val p = FailedVideos(null)
        assertNull(p.say(job("1"), job("2", "missing")))
        assertNull(p.say(job("1"), job("2", "missing")))
        assertEquals(listOf("3"), p.say(job("1"), job("3")))
    }

    @Test fun `remembered after a restart`() {
        val p = phone()
        p.say(job("1"))
        assertNull(FailedVideos(p.known).say(job("1")))
    }

    @Test fun `asked again and failed again is new, and the old message goes`() {
        val p = phone()
        val tag = p.look(listOf(job("1")), "Me", false).say!!.tag
        assertEquals(setOf(tag), p.look(listOf(job("1", "waiting")), "Me", false).takeAway)
        assertEquals(listOf("1"), p.say(job("1")))
    }

    @Test fun `one job seen by itself in another state is forgotten too`() {
        val p = phone()
        val tag = p.look(listOf(job("1")), "Me", false).say!!.tag
        assertEquals(setOf(tag), p.seen(job("1", "waiting")))
        assertEquals(listOf("1"), p.say(job("1")))
    }

    @Test fun `a newer video of the same clip takes the message away, and cancelling it says nothing again`() {
        val p = phone()
        val tag = p.look(listOf(job("1", clip = "c")), "Me", false).say!!.tag
        assertEquals(setOf(tag), p.look(listOf(job("1", clip = "c"), job("2", "waiting", clip = "c", created = 2)), "Me", false).takeAway)
        assertNull(p.say(job("1", clip = "c"), job("2", "cancelled", clip = "c", created = 2)))
    }

    @Test fun `an old failure with a newer video isn't told`() {
        assertNull(phone().say(job("1", clip = "c"), job("2", "done", clip = "c", created = 2)))
    }

    @Test fun `a job missing from a list stays known`() {
        val p = phone()
        p.say(job("1"))
        p.say()
        assertNull(p.say(job("1")))
    }

    @Test fun `several at once are one message, gone when one of them is tried again`() {
        val p = phone()
        val n = p.look(listOf(job("1"), job("2"), job("3")), "Me", false).say!!
        assertEquals(3, n.jobs.size)
        assertEquals(setOf(n.tag), p.look(listOf(job("1", "waiting"), job("2"), job("3")), "Me", false).takeAway)
        assertEquals(emptySet<String>(), p.look(listOf(job("1", "waiting"), job("2", "waiting"), job("3")), "Me", false).takeAway)
    }

    @Test fun `the words are the clip page's`() {
        val j = job("1", title = "Sermon", code = "disk_full", error = "ffmpeg: No space left on device")
        val m = failedMessage(FailedNotice("t", listOf(j)), 65_000, false)
        assertEquals("Video didn't work: Sermon", m.title)
        assertEquals("The PC is out of space. Free some there, then try Extract again.", m.text)
        assertEquals("service.mkv|c1|info", m.open)
        assertEquals("Video didn't work: Clip 3", failedMessage(FailedNotice("t", listOf(job("1"))), 0, false).title)
    }

    @Test fun `with Download when ready it says so, and several name the clips`() {
        val one = failedMessage(FailedNotice("t", listOf(job("1", code = "disk_full"))), 0, true)
        assertEquals("The PC is out of space. Free some there, then try Extract again. It still downloads if you extract it again.", one.text)
        val many = failedMessage(FailedNotice("t", listOf(job("1", title = "Sermon"), job("2"))), 0, false)
        assertEquals(FailedMessage("2 videos didn't work", "Sermon, Clip 3", ""), many)
    }

    @Test fun `a made video deleted or moved since is not news`() {
        val gone = job("1", "missing", reason = "video")
        assertNull(phone().say(job("1", "done")))
        assertNull(phone().say(gone, controller = true))
        // the recording not there is still news
        assertEquals(listOf("2"), phone().say(job("2", "missing")))
        // and it counts as another state: an old failure message goes
        val p = phone()
        val tag = p.look(listOf(job("1")), "Me", false).say!!.tag
        assertEquals(setOf(tag), p.look(listOf(gone), "Me", false).takeAway)
    }

    @Test fun `a job trimmed from memory takes its message along`() {
        val old = linkedMapOf("gone" to "gone")
        for (i in 1..500) old["j$i"] = ""
        val look = FailedVideos(old).look((1..500).map { job("j$it") }, "Me", false)
        assertEquals(setOf("gone"), look.takeAway)
    }

    @Test fun `a clip the PC gave no number is never Clip 0`() {
        val j = job("1").copy(n = 0)
        assertEquals("Clip 7", videoName(j, 7))
        assertEquals("A clip", videoName(j, 0))
        assertEquals("Clip 3", videoName(job("1"), 7))
        assertEquals("Sermon", videoName(job("1", title = "Sermon").copy(n = 0), 7))
        assertEquals("Video didn't work: Clip 7", failedMessage(FailedNotice("t", listOf(j)), 0, false) { 7 }.title)
    }
}
