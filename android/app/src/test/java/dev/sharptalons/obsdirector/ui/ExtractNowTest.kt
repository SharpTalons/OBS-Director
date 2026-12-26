package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.Booth
import dev.sharptalons.obsdirector.core.PcApp
import dev.sharptalons.obsdirector.core.VideoJob
import dev.sharptalons.obsdirector.core.VideoQueue
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Every video is made at once; only the stream holds the PC, and then the app says so. */
class ExtractNowTest {
    private fun job(state: String = "waiting", code: String = "") = VideoJob("j", "a.mkv", "c", 1, "t", "Ama", "", state, 0.0, "", "", 1, errorCode = code)
    private fun app(json: String) = Booth.parseApp(Json.parseToJsonElement(json))!!
    private val streaming = app("""{"running":true,"paused":true,"waitsFor":"stream"}""")
    private val byHand = app("""{"running":true,"paused":true}""")
    private val free = app("""{"running":true,"paused":false}""")
    private val full = "OBS is streaming, so the PC waits. It carries on by itself when the stream ends."
    private fun card(j: VideoJob, app: PcApp) = videoCard(VideoFacts(canExtract = true, controller = true, job = j.state, queue = queuePlace(j, listOf(j), app)))!!

    @Test fun `while OBS streams a waiting video says why`() {
        val c = card(job(), streaming)
        assertEquals("Waiting · OBS is streaming", c.title); assertEquals("Waiting · OBS is streaming", c.short)
        assertEquals(full, c.line)
        assertEquals("Waiting · OBS is streaming", videoWords(job(), null, streaming)!!.first)
        assertEquals(full, pcAppWords(streaming))
    }

    @Test fun `paused by hand, or a PC that says nothing of the stream, is paused as before`() {
        assertEquals("In the queue · paused", card(job(), byHand).title)
        assertEquals("Paused on the PC.", card(job(), byHand).line)
        assertEquals("The PC app is paused.", pcAppWords(byHand))
        // one video paused by hand says so also while the stream holds the list
        assertEquals("In the queue · paused", card(job("paused"), streaming).title)
        assertEquals("In the queue · paused", videoWords(job("paused"), null, streaming)!!.first)
    }

    @Test fun `waiting for OBS to write the clip's end, and the words change by themselves`() {
        val j = job(code = "still_recording")
        assertEquals("In the queue · waiting for OBS to save this moment", VideoQueue.words(j, listOf(j), free))
        assertEquals("In the queue · waiting for OBS to save this moment", videoWords(j, null, free)!!.first)
        assertEquals("In the queue · next", card(job(), free).title)
    }

    @Test fun `what is said once it is asked for`() {
        assertEquals("The PC is extracting the video.", Booth.askedWords(false, free, null))
        assertEquals("It's in the queue.", Booth.askedWords(true, free, null))
        // nothing is being extracted while the PC app is paused by hand or closed
        for (app in listOf(byHand, PcApp(running = false, paused = false))) assertEquals("It's in the queue.", Booth.askedWords(false, app, null))
        for (already in listOf(false, true)) assertEquals("OBS is streaming. The PC extracts this video when the stream ends.", Booth.askedWords(already, streaming, null))
        assertEquals("The PC is extracting the video. 0:40 of this clip wasn't recorded, so it won't be in the video.",
            Booth.askedWords(false, free, notRecordedWords(40_000)))
    }

    @Test fun `a waiting video offers the queue, never another time`() {
        val c = card(job(), free)
        assertEquals("Download when ready", c.button); assertEquals("Video queue", c.second); assertEquals(VideoAct.QUEUE, c.secondAct)
        assertNull(c.note)
    }
}
