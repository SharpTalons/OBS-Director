package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.Booth
import dev.sharptalons.obsdirector.core.BoothClip
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.ObsSpan
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.SafeWrite
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.StudioProjects
import dev.sharptalons.obsdirector.core.VideoEdit
import dev.sharptalons.obsdirector.core.VideoJob
import dev.sharptalons.obsdirector.core.VideoPart
import dev.sharptalons.obsdirector.core.VideoQueue
import dev.sharptalons.obsdirector.core.Wishes
import dev.sharptalons.obsdirector.core.WordBlock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Update: the PC extracts the clip again as it is now, and the new video takes the old one's place by itself. */
class VideoUpdateTest {
    private val dir: File = Files.createTempDirectory("update").toFile()
    private val file = "a.mkv"
    /** the clip as the video has it, and as it is now */
    private val before = Clip("c", 100_000, 160_000, note = "Choir")
    private val now = before.copy(startMs = 110_000, endMs = 150_000)
    private val old = File(dir, "videos/a c-720-old.mp4")
    private lateinit var video: PhoneVideo
    private val sent = ArrayList<Pair<String, Map<String, JsonElement>>>()
    private var suggestAnswer = true
    private var requestAnswer = true

    @Suppress("UNCHECKED_CAST")
    private fun <T> set(obj: Any, field: String, v: T) {
        val f = obj.javaClass.getDeclaredField(field); f.isAccessible = true
        (f.get(obj) as MutableStateFlow<T>).value = v
    }

    private fun recording(c: Clip = now) = Recording(file = "s", startedAt = 0, durationMs = 600_000, session = true,
        obs = listOf(ObsSpan(file, 0, 600_000, 0)), clips = listOf(c))

    private fun listed(c: Clip) = BoothClip(c.id, 1, c.startMs, c.endMs, c.skips, c.label, emptyList(), "Ama", "a", "official", "", false, "")

    private fun json(s: String) = Json.parseToJsonElement(s).jsonObject

    @Before fun start() {
        old.parentFile!!.mkdirs()
        old.writeText("old video")
        video = PhoneVideo(file, "c", "j1", sig = VideoQueue.signature(VideoQueue.cut(before), "Choir"), quality = "720", path = old.path,
            savedUri = "content://saved/old", bytes = 9, lengthMs = 62_000, fromMs = before.startMs, toMs = before.endMs)
        PhoneVideos.root = dir
        PhoneVideos.deleteSaved = {}
        PhoneVideos.folderWords = { "Videos" }
        PhoneVideos.forTests(here = listOf(video), waiting = emptyList())
        set(PhoneVideos, "wantedState", emptyMap<String, PhoneVideos.Wanted>())
        StudioProjects.initIn(File(dir, "studio"))
        ClipStore.init(dir)
        set(ClipStore, "state", listOf(recording()))
        set(Director, "linkState", LinkState.CONNECTED)
        set(Director, "canSendClipListState", true)
        set(Booth, "listsState", mapOf(file to listOf(listed(before))))
        set(Booth, "onceState", true)
        set(Booth, "jobsState", emptyList<VideoJob>())
        for (f in listOf("asked", "before")) Booth.javaClass.getDeclaredField(f).let { it.isAccessible = true; (it.get(Booth) as MutableMap<*, *>).clear() }
        Booth.javaClass.getDeclaredField("sending").let { it.isAccessible = true; (it.get(Booth) as MutableSet<*>).clear() }
        Director.clearToast()
        VideoUpdate.dismiss()
        ClipStudioing.close()
        Booth.send = { cmd, args ->
            synchronized(sent) { sent += cmd to args }
            when {
                cmd == "list.suggest" && suggestAnswer -> json("""{"ok":true,"data":{"file":"$file","clips":[{"id":"c","n":1,"from":110000,"to":150000,"title":"Choir","state":"official"}]}}""")
                cmd == "video.request" && requestAnswer -> json("""{"ok":true,"data":{"state":"queued"}}""")
                else -> json("""{"ok":false,"error":"write_failed"}""")
            }
        }
    }

    @After fun stop() {
        SafeWrite.flush()
        set(Director, "linkState", LinkState.DISCONNECTED)
        set(Director, "canSendClipListState", false)
        set(ClipStore, "state", emptyList<Recording>())
        dev.sharptalons.obsdirector.core.Moved.clear()
    }

    private fun commands() = synchronized(sent) { sent.map { it.first } }
    private fun until(what: () -> Boolean) { val end = System.currentTimeMillis() + 5_000; while (!what()) { check(System.currentTimeMillis() < end) { "never: ${commands()} ${Director.toast.value}" }; Thread.sleep(10) } }
    private fun wish() = PhoneVideos.wanted.value["$file|c"]
    private fun tap(c: Clip = now) = VideoUpdate.tap(recording(c), c)

    private fun job(state: String = "done", of: Clip = now, id: String = "j2", code: String = "", progress: Double = 0.0) =
        VideoJob(id, file, "c", 1, "Choir", "Me", VideoQueue.signature(VideoQueue.cut(of), "Choir"), state, progress, "", "", 5, errorCode = code)

    private fun card(v: PhoneVideo = video, job: VideoJob? = null, wanted: PhoneVideos.Wanted? = wish(), c: Clip = now, listener: Boolean = false,
                     coming: PhoneVideos.Coming? = null, r: Recording = recording(c), noRetry: Boolean = false): VideoCard {
        val part = r.partIn(file, c)!!
        val change = VideoEdit.change(v, part, r, c)
        return videoCard(videoFacts(true, !listener, v, coming, change.takeIf { !it.none }, job, false, wanted, job?.let { queuePlace(it, listOf(it), null) },
            cutNow = VideoQueue.cut(part), listener = listener, noRetry = noRetry))!!
    }

    private fun asked() { tap(); until { "video.request" in commands() && Director.toast.value == Booth.UPDATING } }

    // ---- asking ----

    @Test fun `the changed clip goes to the list first, then the video is asked for`() {
        asked()
        assertEquals(listOf("list.suggest", "video.request"), commands())
        val clip = sent[0].second["clip"] as JsonObject
        assertEquals("110000", clip["from"]!!.jsonPrimitive.content); assertEquals("150000", clip["to"]!!.jsonPrimitive.content)
        // the list the PC answered with is taken in
        assertEquals(110_000L, Booth.lists.value[file]!!.single().fromMs)
        assertNull(ClipStudioing.open.value)
    }

    @Test fun `the wish keeps the size, the new cut and the video it replaces`() {
        asked()
        val w = wish()!!
        assertEquals("720", w.asked); assertEquals("720", w.quality)
        assertEquals("110000,150000,", w.cut); assertEquals("110000,150000,", w.mine)
        assertEquals(video.key, w.replaces); assertEquals(40_000L, w.lengthMs)
    }

    @Test fun `a list that only moved by lining up isn't sent`() {
        val lined = now.copy(startMs = now.startMs + 300)
        dev.sharptalons.obsdirector.core.Moved.record(file, "c", VideoQueue.cut(lined), VideoQueue.cut(now))
        set(Booth, "listsState", mapOf(file to listOf(listed(lined))))
        asked()
        assertEquals(listOf("video.request"), commands())
    }

    @Test fun `a list that can't take the clip stops it, in the usual words`() {
        suggestAnswer = false
        tap()
        until { Director.toast.value != null }
        assertEquals("The PC couldn't save the booth list. Check its disk.", Director.toast.value)
        assertEquals(listOf("list.suggest"), commands())
        assertNull(wish())
        assertTrue(Booth.jobs.value.isEmpty())
    }

    @Test fun `a refused request leaves no wish`() {
        requestAnswer = false
        tap()
        until { Director.toast.value != null }
        assertEquals(listOf("list.suggest", "video.request"), commands())
        assertNull(wish())
    }

    @Test fun `not connected, nothing changes`() {
        set(Director, "linkState", LinkState.DISCONNECTED)
        tap()
        assertEquals("Connect to the PC first.", Director.toast.value)
        assertNull(wish()); assertNull(VideoUpdate.asking.value); assertTrue(commands().isEmpty())
    }

    @Test fun `already in the queue still comes by itself`() {
        set(Booth, "listsState", mapOf(file to listOf(listed(now))))
        set(Booth, "jobsState", emptyList<VideoJob>())
        Booth.javaClass.getDeclaredField("theirs").let { it.isAccessible = true; it.set(Booth, listOf(job("waiting"))) }
        try {
            tap()
            assertEquals(Booth.UPDATING, Director.toast.value)
            assertNotNull(wish())
        } finally { Booth.javaClass.getDeclaredField("theirs").let { it.isAccessible = true; it.set(Booth, emptyList<VideoJob>()) } }
    }

    @Test fun `a video with work on it is asked about first`() {
        val worked = video.copy(additions = listOf("lower third", "title"), words = listOf(WordBlock("w", "title", "Hi", fromMs = 0, toMs = 1000)))
        PhoneVideos.forTests(here = listOf(worked), waiting = emptyList())
        tap()
        val ask = VideoUpdate.asking.value!!
        assertTrue(commands().isEmpty()); assertNull(wish())
        assertEquals("The new video comes without what you added in Clip Studio (lower third, title). Your work is kept in Clip Studio: save it there to put it on the new video.",
            VideoUpdate.words(ask.video))
        VideoUpdate.go(ask.r, ask.c, ask.video)
        until { "video.request" in commands() }
        assertNull(VideoUpdate.asking.value); assertNull(ClipStudioing.open.value)
    }

    @Test fun `Update on the clip page, a row and its menu is this, never Clip Studio`() {
        for (name in listOf("ClipPage", "RecordingsScreen")) {
            val source = File("src/main/java/dev/sharptalons/obsdirector/ui/$name.kt").readText()
            assertTrue(name, Regex("VideoAct\\.UPDATE -> VideoUpdate\\.tap\\(").containsMatchIn(source))
        }
        assertTrue(File("src/main/java/dev/sharptalons/obsdirector/ui/AppShell.kt").readText().contains("VideoUpdateAsk()"))
    }

    // ---- the card ----

    @Test fun `before, Update and no second key`() {
        val c = card(wanted = null)
        assertEquals("Doesn't match the sound", c.title); assertEquals("Update", c.button); assertEquals(VideoAct.UPDATE, c.act); assertFalse(c.again)
    }

    @Test fun `a phone that isn't the controller has no key`() {
        val c = card(wanted = null, listener = true)
        assertEquals("Only the controller can update it", c.line); assertNull(c.button); assertNull(c.act); assertFalse(c.again)
    }

    @Test fun `while it is updated`() {
        asked()
        val waiting = card(job = job("waiting"))
        assertEquals("Updating the video", waiting.title); assertEquals("In the queue · next", waiting.line)
        assertEquals(VideoAct.QUEUE, waiting.act); assertTrue(waiting.quiet); assertEquals("Updating", waiting.short)
        val cutting = card(job = job("cutting", progress = 0.45))
        assertEquals("Updating the video", cutting.title); assertEquals("The PC is cutting it again", cutting.line)
        assertEquals("45%", cutting.percent); assertEquals(0.45f, cutting.extracted); assertEquals("Updating 45%", cutting.short); assertNull(cutting.button)
        val ready = card(job = job("done"))
        assertEquals("Updating the video", ready.title); assertNull(ready.button)
        assertEquals("Downloading to this phone", card(job = job("done"), coming = PhoneVideos.Coming("Coming to the phone · 10%", 0.1f)).title)
    }

    @Test fun `failed, changed again and cancelled`() {
        asked()
        val failed = card(job = job("failed", code = "piece_damaged"))
        assertEquals("Couldn't update the video", failed.title); assertEquals("Try again", failed.button); assertEquals(VideoAct.UPDATE, failed.act)
        val never = card(job = job("failed", code = "nothing_captured"), noRetry = true)
        assertEquals("Couldn't update the video", never.title); assertNull(never.button); assertNull(never.act)
        val again = card(job = job("cutting"), c = now.copy(endMs = 140_000))
        assertEquals("Doesn't match the sound", again.title); assertEquals(VideoAct.UPDATE, again.act); assertFalse(again.again)
        // cancelled on the PC: the list's newest is the old one again
        assertEquals("Doesn't match the sound", card(job = job("done", of = before, id = "j1")).title)
    }

    @Test fun `with the PC away the card says the update goes on`() {
        for (job in listOf(null, "waiting", "paused", "cutting", "checking")) {
            val c = videoCard(VideoFacts(canExtract = false, controller = true, onPhone = true, soundChanged = true, updating = true, away = true, job = job, progress = 0.45))!!
            assertEquals("Updating the video", c.title); assertEquals("Goes on when the PC is back", c.line); assertEquals("Updating", c.short)
            assertNull(c.button); assertNull(c.act); assertNull(c.percent); assertNull(c.second)
        }
    }

    @Test fun `away, an update's wish stands without a job`() {
        val wish = PhoneVideos.Wanted(file, "c", false, "Choir", 40_000, "720", VideoQueue.cut(now), VideoQueue.cut(now), replaces = video.key)
        fun facts(w: PhoneVideos.Wanted, away: Boolean, cut: Clip = now) =
            videoFacts(false, true, video, null, null, null, false, w, cutNow = VideoQueue.cut(cut), away = away)
        assertTrue(facts(wish, away = true).updating); assertTrue(facts(wish, away = true).away)
        // connected with no job known, changed again, or a wish that isn't an update: as before
        assertFalse(facts(wish, away = false).updating)
        assertFalse(facts(wish, away = true, cut = now.copy(endMs = 140_000)).updating)
        assertFalse(facts(wish.copy(replaces = ""), away = true).updating)
        for (name in listOf("ClipPage", "SessionParts")) {
            val source = File("src/main/java/dev/sharptalons/obsdirector/ui/$name.kt").readText()
            assertTrue(name, source.contains("away = link != LinkState.CONNECTED"))
        }
    }

    // ---- deleted while it comes ----

    private val realFetcher = PhoneVideos.fetcher

    /**
     * A download of [done] that hangs until let go. [deaf]: it doesn't hear that it was stopped, as one that has all its bytes.
     * Runs [meanwhile], lets it end, and gives the files it saved to the folder.
     */
    private fun comingWhile(deaf: Boolean, replaces: String = video.key, done: VideoJob = job(), meanwhile: () -> Unit): List<String> {
        val started = CompletableDeferred<File>(); val go = CompletableDeferred<Unit>(); val ended = CountDownLatch(1)
        val saved = ArrayList<String>()
        PhoneVideos.saveCopy = { _, src, _ -> saved += src.name; "content://saved/new" }
        PhoneVideos.fetcher = { _, _, _, out ->
            try {
                out.writeText("new video"); started.complete(out)
                if (deaf) withContext(NonCancellable) { go.await() } else go.await()
                true
            // (as the real one does, a download that is stopped leaves no file)
            } catch (e: CancellationException) { out.delete(); throw e }
            finally { if (!deaf || go.isCompleted) ended.countDown() }
        }
        try {
            PhoneVideos.get(file, "c", done, "720", "Choir", 40_000, replaces)
            val out = runBlocking { withTimeout(5_000) { started.await() } }
            meanwhile()
            go.complete(Unit)
            assertTrue(ended.await(5, TimeUnit.SECONDS))
            // (what follows the fetch runs on: saved and shown, or its file gone)
            until { !out.exists() || PhoneVideos.videos.value[video.key]?.path == out.path }
            Thread.sleep(100)
        } finally { PhoneVideos.fetcher = realFetcher }
        return saved
    }

    private fun nothingCame(saved: List<String>) {
        assertEquals(emptyList<String>(), saved)
        assertTrue(PhoneVideos.videos.value.isEmpty())
        assertEquals(emptyList<String>(), File(dir, "videos").list()!!.filter { it.contains("j2") })
        assertNull(Director.toast.value)
    }

    @Test fun `a video deleted while its new one downloads stays deleted`() {
        for (deaf in listOf(false, true)) {
            start()
            PhoneVideos.update(file, "c", video, VideoQueue.cut(now), "Choir", 40_000)
            nothingCame(comingWhile(deaf) { PhoneVideos.delete(video.key) })
        }
    }

    @Test fun `a clip deleted while its video downloads brings none`() {
        for (deaf in listOf(false, true)) {
            start()
            PhoneVideos.forTests(here = emptyList(), waiting = emptyList())
            PhoneVideos.update(file, "c", video, VideoQueue.cut(now), "Choir", 40_000)
            nothingCame(comingWhile(deaf) { PhoneVideos.checkWishes(emptyList()) })
        }
    }

    @Test fun `a Download pressed by hand goes on, also for a clip only on the booth list`() {
        PhoneVideos.forTests(here = emptyList(), waiting = emptyList())
        set(ClipStore, "state", emptyList<Recording>())
        val saved = comingWhile(deaf = false, replaces = "") { PhoneVideos.checkWishes(emptyList()) }
        assertEquals(1, saved.size)
        assertEquals("j2", PhoneVideos.videos.value[video.key]!!.job)
    }

    @Test fun `a video deleted while the new one is being saved stays deleted`() {
        val deleted = ArrayList<String>()
        PhoneVideos.deleteSaved = { synchronized(deleted) { deleted += it } }
        var gone = false
        PhoneVideos.saveCopy = { _, _, _ -> PhoneVideos.delete(video.key); gone = true; "content://saved/new" }
        val out = File(dir, "videos/a c-720-j2.mp4").apply { writeText("new video") }
        assertFalse(PhoneVideos.arrived(file, "c", job(), "720", "Choir", 40_000, out, video.key, null) { gone })
        assertTrue(PhoneVideos.videos.value.isEmpty()); assertFalse(out.exists())
        until { synchronized(deleted) { "content://saved/new" in deleted } }
    }

    @Test fun `projects stay with the old video when the new one can't be saved`() {
        val other = video.copy(obsFile = "b.mkv")
        PhoneVideos.forTests(here = listOf(other), waiting = emptyList())
        StudioProjects.save(StudioProject("b.mkv|c|p", StudioProject.VIDEO, parts = listOf(VideoPart(old.path, 0, 1000, 5_000)), dirty = true))
        PhoneVideos.saveCopy = { _, _, _ -> null }
        val out = File(dir, "videos/a c-720-j2.mp4").apply { writeText("new video") }
        assertFalse(PhoneVideos.arrived(file, "c", job(), "720", "Choir", 40_000, out, other.key, null))
        runBlocking { StudioProjects.flush() }
        assertNotNull(StudioProjects.load("b.mkv|c|p"))
        assertNull(StudioProjects.load("$file|c|p"))
    }

    // ---- arrival ----

    private fun arrive(done: VideoJob = job(), c: Clip? = null): Boolean {
        val out = File(dir, "videos/a c-720-${done.id}.mp4").apply { writeText("new video") }
        return PhoneVideos.arrived(file, "c", done, "720", "Choir", 40_000, out, video.key, c ?: PhoneVideos.cutOf(video.key, file, "c", done))
    }

    private val saves = ArrayList<Pair<String, String>>()
    private fun folder(works: Boolean = true) {
        PhoneVideos.saveCopy = { oldCopy, src, _ ->
            // the old one is still the clip's video, and whole, while the new one is saved
            assertEquals(old.path, PhoneVideos.videos.value[video.key]!!.path); assertEquals("old video", old.readText())
            saves += oldCopy to src.readText()
            if (works) "content://saved/new" else null
        }
    }

    @Test fun `the new one takes its place once saved, in one saved copy`() {
        folder()
        val deleted = ArrayList<String>()
        PhoneVideos.deleteSaved = { deleted += it }
        assertTrue(arrive())
        val v = PhoneVideos.videos.value[video.key]!!
        assertEquals(listOf("content://saved/old" to "new video"), saves)
        assertEquals("content://saved/new", v.savedUri); assertNotEquals(old.path, v.path)
        assertFalse(old.exists()); assertEquals("new video", File(v.path).readText())
        assertTrue("replace deletes the old copy itself", deleted.isEmpty())
    }

    @Test fun `it has the times of the cut its job was made of`() {
        folder()
        // the clip was changed once more while the video was on its way
        set(ClipStore, "state", listOf(recording(now.copy(endMs = 140_000))))
        PhoneVideos.update(file, "c", video, VideoQueue.cut(now), "Choir", 40_000)
        assertTrue(arrive())
        val v = PhoneVideos.videos.value[video.key]!!
        assertEquals(110_000L, v.fromMs); assertEquals(150_000L, v.toMs)
        assertEquals("Doesn't match the sound", card(v = v, job = job(), wanted = null, c = now.copy(endMs = 140_000)).title)
    }

    @Test fun `a folder that won't take it keeps the old one and says so`() {
        folder(works = false)
        assertFalse(arrive())
        assertEquals(video, PhoneVideos.videos.value[video.key])
        assertEquals("old video", old.readText())
        assertEquals(1, File(dir, "videos").listFiles()!!.count { it.name.endsWith(".mp4") })
        assertEquals("Couldn't update the video: it couldn't be saved to your folder. The old one is kept.", Director.toast.value)
    }

    @Test fun `afterwards it is just on the phone, also when part of the clip was never recorded`() {
        folder()
        // OBS began 10 s into the clip
        val c = Clip("c", 100_000, 160_000, note = "Choir")
        val r = recording(c).copy(obs = listOf(ObsSpan(file, 110_000, 600_000, 0)))
        set(ClipStore, "state", listOf(r))
        val part = r.partIn(file, c)!!
        set(Booth, "listsState", emptyMap<String, List<BoothClip>>())
        assertTrue(arrive(job(of = part)))
        val done = card(v = PhoneVideos.videos.value[video.key]!!, job = job(of = part), wanted = null, c = c, r = r)
        assertEquals("Video on this phone", done.title); assertNull(done.act); assertFalse(done.again)
    }

    @Test fun `a stretch the session lost isn't asked for again and again`() {
        // the session holds nothing of the file from 130 to 135 s
        val r = recording().copy(obs = listOf(ObsSpan(file, 0, 130_000, 0), ObsSpan(file, 135_000, 600_000, 135_000)))
        val v = video.copy(fromMs = 110_000, toMs = 150_000, skips = listOf(dev.sharptalons.obsdirector.core.Skip(130_000, 135_000)))
        assertTrue(VideoEdit.change(v, r.partIn(file, now)!!, r, now).none)
    }

    @Test fun `projects go with a video of another OBS file, in its times`() {
        StudioProjects.save(StudioProject("b.mkv|c|p", StudioProject.VIDEO, parts = listOf(VideoPart("x.mp4", 0, 1000, 5_000), VideoPart("x.mp4", 0, 500)), dirty = true))
        StudioProjects.move("b.mkv|c", "$file|c", 2_000)
        runBlocking { StudioProjects.flush() }
        assertNull(StudioProjects.load("b.mkv|c|p"))
        assertEquals(listOf(7_000L, -1L), StudioProjects.load("$file|c|p")!!.parts.map { it.fileMs })
    }

    @Test fun `a video of another OBS file of the clip is replaced too`() {
        folder()
        val other = video.copy(obsFile = "b.mkv")
        PhoneVideos.forTests(here = listOf(other), waiting = emptyList())
        val out = File(dir, "videos/a c-720-j2.mp4").apply { writeText("new video") }
        PhoneVideos.saveCopy = { _, _, _ -> "content://saved/new" }
        assertTrue(PhoneVideos.arrived(file, "c", job(), "720", "Choir", 40_000, out, other.key, null))
        assertEquals(setOf("$file|c"), PhoneVideos.videos.value.keys)
        assertFalse(old.exists())
    }

    @Test fun `work on the old video becomes a project that moves onto the new one with its words`() {
        folder()
        val word = WordBlock("w", "title", "Hello", fromMs = 15_000, toMs = 17_000)
        // as Clip Studio left it: a part cut off, and words over moment 114 s of the recording
        val parts = listOf(VideoPart(old.path, 1_000, 51_000, 100_000))
        val worked = video.copy(parts = parts, words = listOf(word), additions = listOf("title"), savedAt = 50)
        PhoneVideos.forTests(here = listOf(worked), waiting = emptyList())
        assertTrue(arrive())
        val new = PhoneVideos.videos.value[video.key]!!
        assertTrue(new.words.isEmpty()); assertTrue(new.parts.isEmpty())
        val kept = StudioProjects.load(video.key)!!
        assertEquals(listOf(word), kept.words)
        val moved = loadVideo(new, now, kept)
        assertEquals("Hello", moved.words.single().text)
        // 115 s of the recording was 15 s into the old work; in the new video's cut from 110 s it is 5 s (plus the lead) in
        assertTrue(moved.words.single().fromMs < 15_000)
        assertTrue(moved.parts.all { it.path == new.path }); assertTrue(moved.dirty)
    }

    @Test fun `closed or cut off half way, the kept wish brings it`() {
        asked()
        SafeWrite.flush(); Thread.sleep(200)
        val kept = Json { ignoreUnknownKeys = true }.decodeFromString(ListSerializer(PhoneVideos.Wanted.serializer()), File(dir, "videos-wanted.json").readText()).single()
        assertEquals(video.key, kept.replaces)
        assertEquals(Wishes.Next.FETCH, Wishes.next(kept, VideoQueue.cut(now), listOf(job("done", of = before, id = "j1"), job())).first)
    }

    @Test fun `deleting the video ends its update`() {
        asked()
        PhoneVideos.delete(video.key)
        assertNull(wish())
    }

    @Test fun `every job's video has a file of its own`() {
        val source = File("src/main/java/dev/sharptalons/obsdirector/core/PhoneVideos.kt").readText()
        assertTrue(source.contains("File(dir(), \"\$safe-\$quality-\${job.id"))
    }
}
