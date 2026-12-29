package dev.sharptalons.obsdirector.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** A clip cut anew (Tighten, Undo, Edit audio) while its video is asked for and not here yet: the PC is asked again, once. */
class RecutTest {
    private val dir: File = Files.createTempDirectory("recut").toFile()
    private val file = "a.mkv"
    private val before = Clip("c", 100_000, 160_000, note = "Choir")
    private val after = before.copy(startMs = 110_000, endMs = 150_000)
    private val sent = ArrayList<Pair<String, Map<String, JsonElement>>>()
    private var answers = true

    @Suppress("UNCHECKED_CAST")
    private fun <T> set(obj: Any, field: String, v: T) {
        val f = obj.javaClass.getDeclaredField(field); f.isAccessible = true
        (f.get(obj) as MutableStateFlow<T>).value = v
    }

    private fun recording(c: Clip) = Recording(file = "s", startedAt = 0, durationMs = 600_000, session = true,
        obs = listOf(ObsSpan(file, 0, 600_000, 0)), clips = listOf(c))

    private fun json(s: String) = Json.parseToJsonElement(s).jsonObject
    private fun cut(c: Clip) = VideoQueue.cut(c)
    private fun job(state: String, c: Clip = before, id: String = "j1") =
        VideoJob(id, file, "c", 1, "Choir", "Ama", VideoQueue.signature(cut(c), "Choir"), state, 0.0, "", "", 1)

    @Before fun start() {
        PhoneVideos.root = dir
        PhoneVideos.deleteSaved = {}
        PhoneVideos.forTests(here = emptyList(), waiting = emptyList())
        set(PhoneVideos, "wantedState", emptyMap<String, PhoneVideos.Wanted>())
        set(PhoneVideos, "askedState", emptyMap<String, PhoneVideos.Asked>())
        PhoneVideos.askAgain(false)
        ClipStore.init(dir)
        set(ClipStore, "state", listOf(recording(before)))
        set(Director, "linkState", LinkState.CONNECTED)
        set(Director, "canSendClipListState", true)
        set(Booth, "listsState", emptyMap<String, List<BoothClip>>())
        set(Booth, "onceState", true)
        set(Booth, "jobsState", emptyList<VideoJob>())
        set(Booth, "requestsState", emptyList<VideoRequest>())
        for (f in listOf("asked", "before")) Booth.javaClass.getDeclaredField(f).let { it.isAccessible = true; (it.get(Booth) as MutableMap<*, *>).clear() }
        Booth.javaClass.getDeclaredField("sending").let { it.isAccessible = true; (it.get(Booth) as MutableSet<*>).clear() }
        Director.clearToast()
        Booth.send = { cmd, args ->
            synchronized(sent) { sent += cmd to args }
            when {
                !answers -> null
                cmd == "list.get" -> json("""{"ok":true,"data":{"file":"$file","clips":[]}}""")
                cmd == "video.request" -> json("""{"ok":true,"data":{"state":"queued"}}""")
                else -> json("""{"ok":false,"error":"write_failed"}""")
            }
        }
    }

    @After fun stop() {
        SafeWrite.flush()
        set(Director, "linkState", LinkState.DISCONNECTED)
        set(Director, "canSendClipListState", false)
        set(ClipStore, "state", emptyList<Recording>())
        set(Booth, "jobsState", emptyList<VideoJob>())
        set(PhoneVideos, "wantedState", emptyMap<String, PhoneVideos.Wanted>())
        set(PhoneVideos, "askedState", emptyMap<String, PhoneVideos.Asked>())
    }

    private fun requests() = synchronized(sent) { sent.count { it.first == "video.request" } }
    private fun until(what: () -> Boolean) { val end = System.currentTimeMillis() + 5_000; while (!what()) { check(System.currentTimeMillis() < end) { "never: $sent" }; Thread.sleep(10) } }
    private fun settle() = Thread.sleep(150)
    private fun change(c: Clip = after) = ClipStore.updateClip("s", c)
    private fun wishFor() = PhoneVideos.fetchWhenReady(file, "c", "720", "Choir", 60_000)
    private val wish get() = PhoneVideos.wanted.value["$file|c"]
    private val asked get() = PhoneVideos.asked.value["c"]

    @Test fun waitingForIt() {
        set(Booth, "jobsState", listOf(job("waiting")))
        wishFor()
        change()
        PhoneVideos.askAgain(true)
        until { requests() == 1 && wish?.cut == cut(after) }
        // the old cut's job, done now, isn't the wish's any more
        assertEquals(Wishes.Next.WAIT, Wishes.next(wish!!, cut(after), listOf(job("done"))).first)
        // and it is asked once only, however often it is looked at
        repeat(3) { PhoneVideos.askAgain(true) }
        settle()
        assertEquals(1, requests())
        assertFalse(asked!!.due)
    }

    @Test fun extractingAndExtractedWithNoWish() {
        for (state in listOf("cutting", "done")) {
            stop(); sent.clear(); start()
            set(Booth, "jobsState", listOf(job(state)))
            change()
            PhoneVideos.askAgain(true)
            until { requests() == 1 }
            assertNull("no download nobody asked for", wish)
        }
    }

    @Test fun downloading() {
        val started = CompletableDeferred<Unit>()
        var stopped = false
        PhoneVideos.fetcher = { _, _, _, _ ->
            started.complete(Unit)
            try { CompletableDeferred<Boolean>().await() } catch (e: CancellationException) { stopped = true; throw e }
        }
        try {
            PhoneVideos.get(file, "c", job("done"), "720", "Choir", 60_000)
            until { started.isCompleted }
            change()
            until { stopped }
            // the new one is to come by itself, and the old cut's job isn't taken
            assertEquals(Wishes.Next.CHANGED, Wishes.next(wish!!, cut(after), listOf(job("done"))).first)
            PhoneVideos.askAgain(true)
            until { requests() == 1 && wish?.cut == cut(after) }
            assertNull(PhoneVideos.videos.value["$file|c"])
        } finally { PhoneVideos.fetcher = PhoneVideos::fetchJob }
    }

    @Test fun awayFromThePcItAsksOnReconnecting() {
        wishFor()
        set(Director, "linkState", LinkState.DISCONNECTED)
        change()
        PhoneVideos.askAgain(false)
        settle()
        assertEquals(0, requests())
        assertTrue(asked!!.due)
        set(Director, "linkState", LinkState.CONNECTED)
        PhoneVideos.askAgain(true)
        until { requests() == 1 }
    }

    @Test fun noAnswerIsTriedAgainOnlyOnTheNextConnection() {
        wishFor()
        answers = false
        change()
        PhoneVideos.askAgain(true)
        until { asked?.due == true && synchronized(sent) { sent.isNotEmpty() } }
        settle()
        val tries = synchronized(sent) { sent.size }
        PhoneVideos.askAgain(true)
        settle()
        assertEquals(tries, synchronized(sent) { sent.size })
        answers = true
        PhoneVideos.askAgain(false)
        PhoneVideos.askAgain(true)
        until { requests() == 1 }
    }

    @Test fun onceTheVideoIsHereNothingIsReplacedByItself() {
        val v = File(dir, "v.mp4").apply { writeText("v") }
        PhoneVideos.forTests(here = listOf(PhoneVideo(file, "c", "j1", quality = "720", path = v.path)), waiting = emptyList())
        set(Booth, "jobsState", listOf(job("done")))
        change()
        PhoneVideos.askAgain(true)
        settle()
        assertEquals(0, requests())
        assertNull(asked)
    }

    @Test fun nothingAskedNothingSent() {
        change()
        PhoneVideos.askAgain(true)
        settle()
        assertEquals(0, requests())
        // taken from the queue on the PC: it isn't put back
        set(Booth, "jobsState", listOf(job("cancelled", after)))
        change(before)
        PhoneVideos.askAgain(true)
        settle()
        assertEquals(0, requests())
    }

    @Test fun undoneBeforeItWasAskedAgain() {
        set(Booth, "jobsState", listOf(job("waiting")))
        PhoneVideos.noteAsked(file, "c", cut(before))
        set(Director, "linkState", LinkState.DISCONNECTED)
        change()
        change(before)
        set(Director, "linkState", LinkState.CONNECTED)
        PhoneVideos.askAgain(true)
        settle()
        assertEquals(0, requests())
        assertFalse(asked!!.due)
    }
}
