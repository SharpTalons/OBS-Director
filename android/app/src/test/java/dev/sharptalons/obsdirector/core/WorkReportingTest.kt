package dev.sharptalons.obsdirector.core

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** What the existing work now says of itself for the Queue page; what it did before it still does. */
class WorkReportingTest {
    @get:Rule val temp = TemporaryFolder()
    private val realFetcher = PhoneVideos.fetcher

    @Before fun fresh() {
        ClipStore.init(temp.newFolder("files"))
        PhoneVideos.root = temp.newFolder("videos-root")
        PhoneVideos.forTests(emptyList(), emptyList())
        Director.clearToast()
    }

    @After fun leave() {
        PhoneVideos.fetcher = realFetcher
        PhoneVideos.stopComing("a.mkv|c")
        CaptionMaker.on(null)
        Director.clearToast()
        SafeWrite.flush()
    }

    private val done = VideoJob("j1", "a.mkv", "c", 1, "Choir", "Ama", "", "done", 1.0, "", "", 1)
    private fun until(what: () -> Boolean) = runBlocking { withTimeout(5_000) { while (!what()) delay(10) } }

    @Test fun `a video that didn't come is told as before, and now kept for the page`() {
        // the real fetch, with no PC: what it always said
        PhoneVideos.get("a.mkv", "c", done, "720", "Choir", 40_000)
        until { "a.mkv|c" in PhoneVideos.failedSends.value }
        assertEquals("Connect to the PC first.", Director.toast.value)
        val f = PhoneVideos.failedSends.value.getValue("a.mkv|c")
        assertEquals(listOf("Connect to the PC first.", true, true, "j1", "720", "Choir"), listOf(f.words, f.passing, f.retry, f.job, f.quality, f.title))
        assertTrue(PhoneVideos.coming.value.isEmpty() && PhoneVideos.wanted.value.isEmpty() && PhoneVideos.videos.value.isEmpty())
        PhoneVideos.stopComing("a.mkv|c")
        assertTrue(PhoneVideos.failedSends.value.isEmpty())
    }

    @Test fun `Try again with no PC, or with the PC's video gone, says so`() {
        PhoneVideos.get("a.mkv", "c", done, "720", "Choir", 40_000)
        until { "a.mkv|c" in PhoneVideos.failedSends.value }
        Director.clearToast()
        PhoneVideos.sendAgain("a.mkv|c")
        assertEquals("Connect to the PC first.", Director.toast.value)
        Director.clearToast()
        set(Director, "linkState", LinkState.CONNECTED)
        set(Booth, "listedState", true)
        try {
            PhoneVideos.sendAgain("a.mkv|c")
            assertEquals("The PC doesn't have this video any more. Extract it again.", Director.toast.value)
        } finally {
            set(Director, "linkState", LinkState.DISCONNECTED)
            set(Booth, "listedState", false)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> set(obj: Any, field: String, v: T) {
        val f = obj.javaClass.getDeclaredField(field); f.isAccessible = true
        (f.get(obj) as kotlinx.coroutines.flow.MutableStateFlow<T>).value = v
    }

    @Test fun `a video stopped from the page leaves nothing, and is no failure`() {
        val begun = java.util.concurrent.atomic.AtomicBoolean()
        val stopped = java.util.concurrent.atomic.AtomicBoolean()
        PhoneVideos.fetcher = { _, _, _, _ -> begun.set(true); try { delay(60_000); true } finally { stopped.set(true) } }
        PhoneVideos.get("a.mkv", "c", done, "720", "Choir", 40_000)
        // (one stopped before it has begun never gets as far as the fetcher)
        until { begun.get() }
        PhoneVideos.stopComing("a.mkv|c")
        until { stopped.get() }
        assertTrue(PhoneVideos.coming.value.isEmpty() && PhoneVideos.failedSends.value.isEmpty() && PhoneVideos.videos.value.isEmpty())
    }

    @Test fun `captions say their order, what was stopped, and one can go first`() {
        ClipStore.startSession("s1")
        ClipStore.addClip("s1", Clip("c1", 0, 10_000, createdAt = 1))
        ClipStore.addClip("s1", Clip("c2", 20_000, 30_000, createdAt = 2))
        ClipStore.addClip("s1", Clip("c3", 40_000, 50_000, createdAt = 3))
        CaptionMaker.on(null)
        CaptionMaker.again("c1")
        CaptionMaker.again("c2")
        CaptionMaker.again("c3")
        assertEquals("in the order asked, as before", listOf("c1", "c2", "c3"), CaptionMaker.order.value)
        CaptionMaker.first("c3")
        assertEquals(listOf("c3", "c1", "c2"), CaptionMaker.order.value)
        assertTrue(CaptionMaker.isAsked("c3"))
        CaptionMaker.cancel("c1")
        assertEquals(listOf("c3", "c2"), CaptionMaker.order.value)
        assertEquals(setOf("c1"), CaptionMaker.stopped.value)
    }

    @Test fun `a save that failed says so until it is tried again, and toasts as before`() {
        Director.saveAac("a.mkv")
        until { "a.mkv" in Director.aacFailed.value && Director.toast.value != null } // (the words come just after)
        assertEquals("not_connected", Director.aacFailed.value["a.mkv"])
        assertEquals("Not connected to the PC.", Director.toast.value)
        assertTrue(Director.aacJobs.value.isEmpty())
    }

    @Test fun `waveforms say why they wait, only while a session is left to draw`() {
        assertNull(Waveforms.heldBy(false, false, false, false, false))
        assertEquals("Waiting until you stop monitoring", Waveforms.heldBy(true, true, true, true, true))
        assertEquals("Waiting for a video to arrive", Waveforms.heldBy(false, true, false, false, false))
        assertEquals("Waiting for a file to be made ready", Waveforms.heldBy(false, false, true, false, false))
        assertEquals("Waiting for the clip list to be checked", Waveforms.heldBy(false, false, false, true, false))
        assertEquals("Waiting: power saving is on", Waveforms.heldBy(false, false, false, false, true))
        val left = Recording("a", 1, session = true, segments = listOf(AudioSeg("x", 0, 1000)))
        assertEquals("w", Waveforms.stillWaiting("w", true, listOf(left), emptySet()))
        assertNull(Waveforms.stillWaiting("w", true, listOf(left.copy(envelope = listOf(1f))), emptySet()))
        assertNull(Waveforms.stillWaiting("w", true, listOf(left), setOf("a")))
        assertNull(Waveforms.stillWaiting("w", false, listOf(left), emptySet()))
        assertNull(Waveforms.stillWaiting(null, true, listOf(left), emptySet()))
    }
}
