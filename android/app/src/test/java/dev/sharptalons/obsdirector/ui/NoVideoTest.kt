package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.VideoJob
import dev.sharptalons.obsdirector.core.VideoQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A video that failed because nothing of the clip was captured: asking again would only fail again. */
class NoVideoTest {
    private val clip = Clip("c", 100_000, 140_000)
    private fun job(code: String, of: Clip = clip) =
        VideoJob("j", "a.mkv", "c", 1, "", "Me", VideoQueue.signature(VideoQueue.cut(of), ""), "failed", 0.0, "now", "", "said", 1, errorCode = code)
    private fun card(code: String, now: Clip = clip, controller: Boolean = true) =
        videoCard(VideoFacts(canExtract = true, controller = controller, job = "failed", errorCode = code, noRetry = sameFailureAgain(job(code), now)))!!

    @Test fun `nothing captured has no key`() {
        for (controller in listOf(true, false)) {
            val c = card("nothing_captured", controller = controller)
            assertEquals("This clip has no video", c.title)
            assertNull(c.button); assertNull(c.act); assertNull(c.second)
        }
    }

    @Test fun `the same with a changed clip has one`() {
        for (now in listOf(clip.copy(startMs = 90_000), clip.copy(endMs = 150_000))) {
            val c = card("nothing_captured", now)
            assertEquals("Extract again", c.button); assertEquals(VideoAct.EXTRACT_AGAIN, c.act)
        }
        assertEquals("Ask again", card("nothing_captured", clip.copy(startMs = 90_000), controller = false).button)
    }

    @Test fun `another code has one`() {
        val c = card("piece_damaged")
        assertEquals("The video didn't work", c.title); assertEquals("Extract again", c.button); assertEquals(VideoAct.EXTRACT_AGAIN, c.act)
    }

    @Test fun `what a new try would be cut from decides`() {
        assertTrue(sameFailureAgain(job("nothing_captured"), clip))
        assertFalse(sameFailureAgain(job("nothing_captured"), clip.copy(endMs = 150_000)))
        assertFalse(sameFailureAgain(job("disk_full"), clip))
        // a clip this phone doesn't know can't be seen to have changed
        assertTrue(sameFailureAgain(job("nothing_captured"), null))
        assertFalse(sameFailureAgain(null, clip))
    }

    @Test fun `its message doesn't say it downloads after another try`() {
        val n = dev.sharptalons.obsdirector.core.FailedNotice("t", listOf(job("nothing_captured")))
        assertEquals("said", dev.sharptalons.obsdirector.core.failedMessage(n, 0, true).text)
    }
}
