package dev.sharptalons.obsdirector.core

import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.combine
import android.content.Context
import dev.sharptalons.obsdirector.net.data
import dev.sharptalons.obsdirector.net.ok
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File

/** A clip's real video, brought from the PC to this phone (To phone). */
@Serializable
data class PhoneVideo(
    /** the OBS recording and the clip it's the video of */
    val obsFile: String,
    val clipId: String,
    /** the video job on the PC it came from, and the clip as it was then */
    val job: String,
    val sig: String = "",
    /** what was asked of the PC: "full", or a copy's size ("720") */
    val quality: String,
    /** the working copy in the app's storage (played and edited from here) */
    val path: String,
    /** where it was saved for the person: OBS Director › Videos */
    val savedUri: String = "",
    val name: String = "",
    val bytes: Long = 0,
    val savedAt: Long = 0,
    val lengthMs: Long = 0,
    /** what Clip Studio added to it, in words ("lower third", "title"…); empty for the video as the PC made it */
    val additions: List<String> = emptyList(),
    /** the clip in the OBS recording (file times) as this video has it, to see when its sound changes */
    val fromMs: Long = 0,
    val toMs: Long = 0,
    val skips: List<Skip> = emptyList(),
    /** the plain video as the PC made it, kept out of sight for Start again; empty until it is first edited */
    val original: String = "",
    /** how the video is put together, in order; empty: the plain video, whole */
    val parts: List<VideoPart> = emptyList(),
    /** the words on it (Title, Lower third, Text), in its own times */
    val words: List<WordBlock> = emptyList(),
    /** the photos over it (Clip Studio's Picture, Photo), in its own times */
    val photos: List<PhotoBlock> = emptyList(),
    /** the video without words, as [parts] put it together, for Clip Studio's preview; empty: the original */
    val base: String = "",
    /** the clip's sound as the person chose to leave it (Leave it as it is): no note about it until it changes again */
    val keptAs: String = "",
    /** stretches of the OBS recording (its own times) the person took out of the video in Clip Studio ([Cuts.dropped]): not a change of the clip's sound */
    val cutOut: List<Skip> = emptyList(),
    /** the Clip Studio project this video was made into ([dev.sharptalons.obsdirector.ui.madeOf]); "" when it wasn't, or was before this was kept */
    val madeOf: String = "",
    /** the picture's true size as read from the file ("480p"); "" for videos saved before this was kept */
    val size: String = "",
) {
    val key: String get() = "$obsFile|$clipId"
    /** how its size is said: the true one, else what was asked for */
    val said: String get() = size.ifBlank { VideoSizes.label(quality) }
}

/**
 * The videos on this phone, one per clip: the controller asks the PC for a clip's finished
 * video at phone size (720p, made on the PC first) or full size, and it comes over Wi-Fi from the
 * PC's web port, then is saved to OBS Director › Videos. Listeners can't: only the controller gets
 * video from the PC.
 */
object PhoneVideos {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Context
    /** the app's files folder */
    internal lateinit var root: File
    /** how a saved copy is deleted (tests have no phone to do it on) */
    internal var deleteSaved: (String) -> Unit = { SavedFiles.delete(app, it) }

    internal fun forTests(here: List<PhoneVideo>, waiting: List<PhoneVideo>) {
        videosState.value = here.associateBy { it.key }
        lost.clear()
        waiting.forEach { lost[it.key] = it }
        listRead = true
    }

    private val videosState = MutableStateFlow<Map<String, PhoneVideo>>(emptyMap())
    /** "obs file|clip id" -> its video on this phone */
    val videos: StateFlow<Map<String, PhoneVideo>> get() = videosState

    /** What a video on its way is doing: a few words and how far it is (0..1, or null when not known). */
    data class Coming(val words: String, val fraction: Float?)
    private val comingState = MutableStateFlow<Map<String, Coming>>(emptyMap())
    val coming: StateFlow<Map<String, Coming>> get() = comingState
    private val running = java.util.concurrent.ConcurrentHashMap<String, Job>()

    private val failedState = MutableStateFlow<Map<String, SendFailure>>(emptyMap())
    /** "obs file|clip id" -> a video tapped for that didn't come, and nothing else will bring it (for the Queue page) */
    val failedSends: StateFlow<Map<String, SendFailure>> get() = failedState
    private val lastWords = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Try again for [failedSends]' [key]: the same video, asked for in the same size. */
    fun sendAgain(key: String) {
        val f = failedState.value[key] ?: return
        val job = Booth.jobs.value.firstOrNull { it.id == f.job } ?: return Director.toast(
            // (the PC's list is empty until it has come on this connection)
            if (Director.link.value != LinkState.CONNECTED || !Booth.listed.value) "Connect to the PC first."
            else "The PC doesn't have this video any more. Extract it again.")
        get(key.substringBeforeLast('|'), key.substringAfterLast('|'), job, f.quality, f.title, f.lengthMs, f.replaces)
    }

    /** Stop a video coming to this phone, or wished for: nothing of it is saved. */
    fun stopComing(key: String) {
        cancel(key)
        comingState.update { it - key }
        failedState.update { it - key }
        forget(key)
    }

    private val roomState = MutableStateFlow<Map<String, Long>>(emptyMap())
    /** "obs file|clip id" -> the bytes a wished video needs, while this phone has no room for it */
    val noRoom: StateFlow<Map<String, Long>> get() = roomState
    private val again = MutableStateFlow(0)
    /** Look again at what waits for room (or anything else): the app was opened, or Try again. */
    fun retry() { again.value++ }

    private val json = Json { ignoreUnknownKeys = true }

    /** kept in the list with their working file gone: brought back from the saved copy, never forgotten */
    private val lost = java.util.concurrent.ConcurrentHashMap<String, PhoneVideo>()

    /** a video file in OBS Director › Videos that nothing in the list knows (after the app was installed again, say) */
    data class Unlisted(val address: String, val name: String, val bytes: Long, val savedAt: Long)
    private val unlistedState = MutableStateFlow<List<Unlisted>>(emptyList())
    val unlisted: StateFlow<List<Unlisted>> get() = unlistedState

    /** A video asked to come to this phone by itself once the PC has made it (Send to this phone: when it's ready). */
    @Serializable
    data class Wanted(val obsFile: String, val clipId: String, val small: Boolean, val title: String, val lengthMs: Long, val quality: String = "",
                      /** the cut asked for ([VideoQueue.cut]; [Wishes.ANY] when it isn't known; "" in a wish saved before this was kept) */
                      val cut: String = "",
                      /** this phone's own clip's cut when it was asked ("" for a booth clip the phone hasn't got) */
                      val mine: String = "",
                      /** that there was no room has been said */
                      val told: Boolean = false,
                      /** Update: the key of the video on this phone that the new one takes the place of; "" for a plain wish */
                      val replaces: String = "") {
        /** "720", "1080" or "full" (the original); wishes saved before 0.28 only said small or not */
        val asked: String get() = quality.ifBlank { if (small) "720" else "full" }
    }
    private val wantedState = MutableStateFlow<Map<String, Wanted>>(emptyMap())
    /** "obs file|clip id" -> how it should come, for videos that come by themselves when ready */
    val wanted: StateFlow<Map<String, Wanted>> get() = wantedState

    /**
     * A video this phone asked the PC for and hasn't got yet: the cut it asked for. [due]: the clip was cut anew since, and
     * the PC is to be asked again.
     */
    @Serializable
    data class Asked(val obsFile: String, val clipId: String, val cut: String, val due: Boolean = false)
    private val askedState = MutableStateFlow<Map<String, Asked>>(emptyMap())
    /** clip id -> what was asked */
    internal val asked: StateFlow<Map<String, Asked>> get() = askedState
    /** what was asked again on this connection, so nothing is asked twice */
    private val tried = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** the videos coming now, as wishes: a change of the clip makes one of them, for the new cut */
    private val comingAs = java.util.concurrent.ConcurrentHashMap<String, Wanted>()

    /** the kept list was read (or there is none): only then is a photo no video has really loose */
    private var listRead = false

    fun init(context: Context) {
        app = context.applicationContext
        root = app.filesDir
        val read = runCatching { json.decodeFromString<List<PhoneVideo>>(store().readText()) }
        // a missing list with photos still here isn't "no videos": nothing says what uses them
        listRead = read.isSuccess || !store().exists() && dir().list().isNullOrEmpty()
        if (store().exists() && !read.isSuccess) SafeWrite.setAside(store())
        val (here, gone) = splitVideos(read.getOrDefault(emptyList()))
        videosState.value = here.associateBy { it.key }
        lost.clear()
        gone.forEach { lost[it.key] = it }
        if (wantedStore().exists() && runCatching { json.decodeFromString<List<Wanted>>(wantedStore().readText()) }.isFailure) SafeWrite.setAside(wantedStore())
        wantedState.value = runCatching {
            json.decodeFromString<List<Wanted>>(wantedStore().readText()).associateBy { "${it.obsFile}|${it.clipId}" }
        }.getOrDefault(emptyMap())
        askedState.value = runCatching { json.decodeFromString<List<Asked>>(askedStore().readText()).associateBy { it.clipId } }.getOrDefault(emptyMap())
        // a clip cut anew is asked of the PC again once it can be: when connected, and after an answer that was waited for
        scope.launch {
            val on = combine(Booth.listed, Booth.available, Director.link) { listed, booth, link -> listed && booth && link == LinkState.CONNECTED }
            combine(on, askedState, Booth.jobs, Booth.requests, ClipStore.recordings) { now, _, _, _, _ -> now }.collect { askAgain(it) }
        }
        // a clip deleted (in any way) takes its wish with it; a wish saved before the cut was kept takes the clip's
        look()
        scope.launch {
            combine(ClipStore.recordings, wantedState, SyncManager.times, RescueRun.running) { recs, wishes, _, _ -> recs to wishes }.collect { (recs, wishes) ->
                if (!ClipStore.loadedOk) return@collect
                // videos whose clip was made again under another id are tied to it first, as the list heals and the PC's word
                // comes: its wish moves with it, and isn't dropped. Never on a list still being put back together
                if (!RescueRun.running.value && !ClipStore.rescue.value.needed) retie(recs, SyncManager.times.value.associate { it.file to it.startedAt })
                if (wishes !== wantedState.value) return@collect
                checkWishes(recs, wishes)
            }
        }
        // a wanted video sets off as soon as its job on the PC is done, this phone is connected to it and is the controller,
        // and the PC's list has come on this connection. The wish is kept until the video is here
        scope.launch {
            val here = combine(Booth.listed, Booth.available, Director.link, Director.canSendClipList) { listed, booth, link, controller ->
                listed && booth && link == LinkState.CONNECTED && controller
            }
            combine(here, Booth.jobs, wantedState, again) { on, jobs, wishes, _ -> if (on) wishes to jobs else null }
                .collect { now -> now?.let { (wishes, jobs) -> wishes.keys.forEach { key -> wantedState.value[key]?.let { follow(key, it, jobs) } } } }
        }
        // room can be made on the phone at any time
        scope.launch {
            while (true) { delay(30_000); if (roomState.value.isNotEmpty()) retry() }
        }
    }

    /** A clip deleted takes its wish with it, and the video on its way for it; see [Wishes.check]. */
    internal fun checkWishes(recs: List<Recording>, wishes: Map<String, Wanted> = wantedState.value) {
        for ((key, w) in wishes) {
            val kept = Wishes.check(w, mineOf(recs, w.obsFile, w.clipId))
            if (kept == null) { forget(key); cancel(key) } else if (kept != w) change(key) { kept }
        }
    }

    /**
     * Looks again at which videos are on this phone: one whose working file is gone is copied back from its saved copy, and
     * video files in OBS Director › Videos that the list doesn't know are listed. Off the main thread.
     */
    fun look() {
        scope.launch {
            setApartVanished()
            for (v in lost.values.toList()) bringBack(v)
            val known = (videosState.value.values + lost.values)
            val addresses = known.map { SavedFiles.current(it.savedUri) }.toSet()
            val same = known.map { it.name to it.bytes }.toSet()
            unlistedState.value = runCatching { SavedFiles.videosThere(app) }.getOrDefault(emptyList())
                .filter { it.address !in addresses && (it.name to it.bytes) !in same }
        }
    }

    @Synchronized
    private fun setApartVanished() {
        val vanished = videosState.value.values.filter { !File(it.path).exists() }
        vanished.forEach { lost[it.key] = it }
        if (vanished.isNotEmpty()) videosState.update { all -> all - vanished.map { it.key }.toSet() }
    }

    /** being copied back now, by path */
    private val copying = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Copying takes a while, so nothing else waits for it: only putting the finished copy in its place is one step with the list. */
    internal fun bringBack(v: PhoneVideo, room: (Long) -> Boolean = ::roomFor, open: () -> java.io.InputStream? = { SavedFiles.open(app, v.savedUri) }) {
        // deleted meanwhile: it stays deleted
        if (v.savedUri.isEmpty() || lost[v.key] !== v || v.key in videosState.value || !room(v.bytes)) return
        if (!copying.add(v.path)) return
        try { copyBack(v, { part -> placeBack(v.path, part) }, open) } finally { copying.remove(v.path) }
    }

    /** The whole copy [part] becomes the working file at [path]; false when the video was deleted, or came anew, meanwhile. */
    @Synchronized
    private fun placeBack(path: String, part: File): Boolean {
        // looked up again: it may have been tied to its clip, or its saved copy moved, while it was copied
        val v = lost.values.firstOrNull { it.path == path } ?: return false
        if (v.key in videosState.value || File(path).exists()) return false
        SafeWrite.replace(part, File(path))
        // what Clip Studio kept beside it went with it
        val back = v.copy(original = v.original.takeIf { it.isNotEmpty() && File(it).exists() }.orEmpty(),
            base = v.base.takeIf { it.isNotEmpty() && File(it).exists() }.orEmpty())
        lost.remove(v.key)
        videosState.update { it + (back.key to back) }
        save()
        AppLog.i("video", "A video was copied back from its saved copy.")
        return true
    }

    private fun roomFor(bytes: Long): Boolean = PhoneStorage.read(app).let { dev.sharptalons.obsdirector.ui.enoughRoom(bytes, it.freeBytes, it.totalBytes) }

    /** See [VideoTies]. The video, its wish and its Clip Studio projects take the clip's id. */
    @Synchronized
    private fun retie(recs: List<Recording>, starts: Map<String, Long>) {
        val all = videosState.value.values + lost.values
        val ties = VideoTies.find(all, recs, starts, ClipStore.deleted.clips).toMutableMap()
        // a wish with no video yet is tied by what the clip was
        for (w in wantedState.value.values) {
            val key = "${w.obsFile}|${w.clipId}"
            if (key !in ties && recs.none { r -> r.clips.any { it.id == w.clipId } })
                recs.flatMap { it.clips }.filter { it.was == w.clipId }.singleOrNull()?.let { ties[key] = it.id }
        }
        if (ties.isEmpty()) return
        for ((key, id) in ties) {
            val obsFile = key.substringBeforeLast('|')
            val old = key.substringAfterLast('|')
            val now = "$obsFile|$id"
            val entry = recs.firstOrNull { r -> r.clips.any { it.id == id } } ?: continue
            // the new projects first: a phone switched off half way has both, and it is done again
            StudioProjects.rekey(key, now, "${entry.file}|$id", old)
            fun moved(v: PhoneVideo) = v.copy(clipId = id, madeOf = v.madeOf.replace("|$old", "|$id"))
            videosState.value[key]?.let { v -> videosState.update { it - key + (now to moved(v)) } }
            lost.remove(key)?.let { lost[now] = moved(it) }
            wantedState.value[key]?.let { w -> wantedState.update { it - key + (now to w.copy(clipId = id, replaces = w.replaces.replace("|$old", "|$id"))) } }
            AppLog.i("video", "A video is tied to its clip again.")
        }
        save()
        saveWanted()
    }

    private fun mineOf(recs: List<Recording>, obsFile: String, clipId: String) = ClipLists.of(recs, obsFile).firstOrNull { it.id == clipId }
        // a video asked for from a recording the clip doesn't belong to (any more): its part there
        ?: recs.firstNotNullOfOrNull { r -> r.clips.firstOrNull { it.id == clipId }?.let { r.partIn(obsFile, it) } }

    /** What [w]'s clip's job on the PC means for it. */
    private fun follow(key: String, w: Wanted, jobs: List<VideoJob>) {
        if (w.cut.isEmpty()) return
        val (next, job) = Wishes.next(w, mineOf(ClipStore.recordings.value, w.obsFile, w.clipId)?.let(VideoQueue::cut), jobs)
        if (next != Wishes.Next.FETCH) roomState.update { it - key }
        when (next) {
            // a failed one is told by [FailedNews], with the wish's own words added; the wish stays for another try
            Wishes.Next.WAIT, Wishes.Next.CHANGED, Wishes.Next.FAILED -> {}
            // taken from the queue on the PC
            Wishes.Next.DROP -> forget(key)
            Wishes.Next.FETCH -> {
                job!!
                if (running[key]?.isActive == true) return
                val bytes = VideoSizes.bytes(job.video, w.lengthMs, VideoSizes.effective(w.asked, job.video))
                val space = PhoneStorage.read(app)
                if (!dev.sharptalons.obsdirector.ui.enoughRoom(bytes, space.freeBytes, space.totalBytes)) {
                    if (!w.told) {
                        change(key) { it.copy(told = true) }
                        Director.toast("Not enough room on this phone for the video. It comes when there is room.")
                    }
                    // after the words: whoever sees this state has had them
                    roomState.update { it + (key to bytes) }
                    return
                }
                roomState.update { it - key }
                get(w.obsFile, w.clipId, job, w.asked, w.title, w.lengthMs, w.replaces) { came ->
                    // a lost connection keeps the wish for next time; anything else was said, and Download stays on offer
                    if (came || Director.link.value == LinkState.CONNECTED) forget(key)
                }
            }
        }
    }

    /** Download when ready: bring the video here by itself once the PC has made it, in [quality]. A second choice replaces the first. */
    fun fetchWhenReady(obsFile: String, clipId: String, quality: String, title: String, lengthMs: Long) {
        val key = "$obsFile|$clipId"
        val mine = mineOf(ClipStore.recordings.value, obsFile, clipId)?.let(VideoQueue::cut)
        val listed = Booth.lists.value[obsFile]?.firstOrNull { it.id == clipId }
        val theirs = listed?.let { VideoQueue.cut(Clip(it.id, it.fromMs, it.toMs, skips = it.skips)) }
        // the cut of the job that is there, else the one the PC would make
        val job = Booth.jobs.value.filter { it.file == obsFile && it.clipId == clipId && it.kind.isEmpty() }.maxByOrNull { it.created }
        val cut = listOfNotNull(theirs, mine).firstOrNull { job != null && VideoQueue.sameCut(job, it) }
            ?: theirs?.takeIf { listed.state == "official" } ?: mine ?: theirs ?: Wishes.ANY
        wantedState.update { it + (key to Wanted(obsFile, clipId, quality == "720", title, lengthMs, quality, cut, mine.orEmpty())) }
        roomState.update { it - key }
        saveWanted()
    }

    /**
     * Update: the clip is asked of the PC again, cut as [cut]; that video comes by itself in the size [old] was asked in, and
     * takes its place.
     */
    fun update(obsFile: String, clipId: String, old: PhoneVideo, cut: String, title: String, lengthMs: Long) {
        val key = "$obsFile|$clipId"
        wantedState.update { it + (key to Wanted(obsFile, clipId, old.quality == "720", title, lengthMs, old.quality, cut, mineCut(obsFile, clipId).orEmpty(), replaces = old.key)) }
        roomState.update { it - key }
        saveWanted()
    }

    /** This phone's own clip's cut in [obsFile] as it stands; null when it hasn't got it. */
    fun mineCut(obsFile: String, clipId: String): String? = mineOf(ClipStore.recordings.value, obsFile, clipId)?.let(VideoQueue::cut)

    /** The clip was asked of the PC again, cut as [cut]: a wish for it goes on, with its size, for this one. */
    fun askedAgain(obsFile: String, clipId: String, cut: String) {
        val mine = mineOf(ClipStore.recordings.value, obsFile, clipId)?.let(VideoQueue::cut).orEmpty()
        change("$obsFile|$clipId") { it.copy(cut = cut, mine = mine, told = false) }
    }

    /** [clipId]'s video was asked of the PC, cut as [cut]. */
    internal fun noteAsked(obsFile: String, clipId: String, cut: String) = setAsked(clipId, Asked(obsFile, clipId, cut))

    internal fun setAsked(clipId: String, a: Asked?) {
        if (askedState.value[clipId] == a) return
        askedState.update { if (a == null) it - clipId else it + (clipId to a) }
        saveAsked()
    }

    private fun askedStore() = File(root, "videos-asked.json")
    @Synchronized
    private fun saveAsked() {
        val store = askedStore()
        val text = json.encodeToString(askedState.value.values.toList())
        SafeWrite.later(store.path) { SafeWrite.text(store, text) }
    }

    /** A video of the clip is on this phone, and no other (a new one, or a bigger size) is still to come. */
    private fun have(clipId: String) = (videosState.value.values + lost.values).any { it.clipId == clipId } &&
        wantedState.value.values.none { it.clipId == clipId }

    /**
     * This phone's clip [clipId] was cut anew (Tighten, its Undo, Edit audio). A video asked for and not here yet is asked
     * for again for the new cut, and one of the old cut on its way stops. One already here stays: Update offers the new one.
     * (A bigger size still to come while a copy is here is one asked for and not here yet.)
     */
    fun recut(clipId: String) {
        // first of all, nothing of the old cut goes on coming, whether or not a copy is here
        val coming = comingAs.filter { it.value.clipId == clipId && running[it.key]?.isActive == true }
        for ((key, w) in coming) {
            cancel(key)
            comingState.update { it - key }
            // it was tapped for, so the new one comes by itself
            if (key !in wantedState.value) { wantedState.update { it + (key to w) }; saveWanted() }
        }
        if (have(clipId)) return setAsked(clipId, null)
        val wish = wantedState.value.values.firstOrNull { it.clipId == clipId }
        val had = askedState.value[clipId]
            ?: wish?.let { Asked(it.obsFile, clipId, it.cut) }
            ?: Booth.jobs.value.filter { it.clipId == clipId && it.kind.isEmpty() && it.state != "cancelled" }.maxByOrNull { it.created }?.let { Asked(it.file, clipId, "") }
            ?: Booth.requests.value.firstOrNull { it.clip.id == clipId }?.let { Asked(it.file, clipId, "") }
        val asked = had ?: coming.values.firstOrNull()?.let { Asked(it.obsFile, clipId, it.cut) } ?: return
        setAsked(clipId, asked.copy(due = true))
        // (back to the cut it had: the wish for it goes on)
        retry()
    }

    /** Asks the PC again for each clip that is due, once. */
    internal fun askAgain(connected: Boolean) {
        if (!connected) { tried.clear(); return }
        for (a in askedState.value.values.filter { it.due }) {
            val id = a.clipId
            val recs = ClipStore.recordings.value
            val r = recs.firstOrNull { r -> r.clips.any { it.id == id } }
            val c = r?.clips?.firstOrNull { it.id == id }
            if (c == null || have(id)) { if (ClipStore.loadedOk) setAsked(id, null); continue }
            val file = r.homeFile(c) ?: a.obsFile
            val inFile = r.partIn(file, c) ?: continue
            val cut = mineCut(file, id) ?: VideoQueue.cut(inFile)
            val jobs = Booth.jobs.value.filter { it.clipId == id && it.kind.isEmpty() }
            when {
                // cut back to what was asked: nothing to ask
                cut == a.cut -> setAsked(id, a.copy(due = false))
                // taken from the queue on the PC: it isn't put back
                jobs.isNotEmpty() && jobs.all { it.state == "cancelled" } -> setAsked(id, null)
                // the controller's yes or no comes first
                Booth.requests.value.any { it.clip.id == id } -> {}
                "$id|$cut" !in tried -> {
                    // a wish follows its clip to the recording it is in now
                    wantedState.value.filterValues { it.clipId == id && it.obsFile != file }.forEach { (key, w) ->
                        wantedState.update { it - key + ("$file|$id" to w.copy(obsFile = file)) }
                        saveWanted()
                    }
                    val official = Booth.lists.value[file]?.firstOrNull { it.id == id }?.state == "official"
                    if (Booth.requestVideo(file, id, inFile, personal = !official, quiet = true)) tried += "$id|$cut"
                }
            }
        }
    }

    /** Not to come by itself after all. */
    fun dontFetch(obsFile: String, clipId: String) = forget("$obsFile|$clipId")

    private fun change(key: String, how: (Wanted) -> Wanted) {
        wantedState.update { all -> all[key]?.let { all + (key to how(it)) } ?: all }
        saveWanted()
    }

    private fun forget(key: String) {
        wantedState.update { it - key }
        roomState.update { it - key }
        saveWanted()
    }

    private fun wantedStore() = File(root, "videos-wanted.json")
    @Synchronized
    private fun saveWanted() {
        val store = wantedStore()
        val text = json.encodeToString(wantedState.value.values.toList())
        SafeWrite.later(store.path) { SafeWrite.text(store, text) }
    }

    /** The video's height as people say it ("1080p", "720p", "480p"), read from the file; [fallback] when it can't be read. */
    private fun qualityOf(f: File, fallback: String): String = runCatching {
        val m = android.media.MediaMetadataRetriever()
        try {
            m.setDataSource(f.path)
            val w = m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 0
            val h = m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 0
            // a portrait video is named by its short side too: 1080 x 1920 is 1080p
            val short = minOf(w, h).takeIf { it > 0 } ?: maxOf(w, h)
            if (short > 0) "${short}p" else fallback
        } finally { m.release() }
    }.getOrDefault(fallback)

    private fun store() = File(root, "videos.json")
    private fun dir() = File(root, "videos").apply { mkdirs() }

    /** written beside the list and renamed over it, so it is never left half written */
    @Synchronized
    private fun save(): Boolean {
        val here = videosState.value
        return SafeWrite.text(store(), json.encodeToString(here.values + lost.values.filter { it.key !in here }))
    }

    /** Brings the video of [job] (a clip of [obsFile]) to this phone. Only the best copy of a clip is
     *  kept: a better or equal one of the same clip, as it is now, already here means nothing comes. [replaces]: see [Wanted]. */
    fun get(obsFile: String, clipId: String, job: VideoJob, asked: String, title: String, lengthMs: Long, replaces: String = "", after: ((Boolean) -> Unit)? = null) {
        val key = "$obsFile|$clipId"
        synchronized(running) { start(key, obsFile, clipId, job, asked, title, lengthMs, replaces, after) }
    }

    private fun start(key: String, obsFile: String, clipId: String, job: VideoJob, asked: String, title: String, lengthMs: Long, replaces: String, after: ((Boolean) -> Unit)?) {
        if (running[key]?.isActive == true) return
        // a size at or above the video's own is the original
        val quality = VideoSizes.effective(asked, job.video)
        videosState.value[key]?.let { have ->
            if (have.sig == job.sig && (job.sig.isNotEmpty() || have.job == job.id) && VideoSizes.rank(have.quality) >= VideoSizes.rank(quality) && File(have.path).exists()) {
                Director.toast("This phone already has it in ${have.said}.")
                after?.invoke(true)
                return
            }
        }
        // the cut the job was made of, as it is known now: the clip may be changed again before the video is here
        val made = cutOf(key, obsFile, clipId, job)
        val of = made?.let(VideoQueue::cut) ?: "-"
        comingAs[key] = Wanted(obsFile, clipId, quality == "720", title, lengthMs, quality, of, of, replaces = replaces)
        failedState.update { it - key }
        lastWords.remove(key)
        val work = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            var came = false
            try {
                came = fetch(key, obsFile, clipId, job, quality, title, lengthMs, replaces, made)
            } finally {
                comingState.update { it - key }
                running.remove(key, coroutineContext[Job])
            }
            after?.invoke(came)
            // a wish still there brings it by itself; else it is the person's to try again
            if (!came && key !in wantedState.value) lastWords[key]?.let { words ->
                val again = !words.startsWith("Only the controller") && !words.startsWith("The PC doesn't have this video")
                val passing = Director.link.value != LinkState.CONNECTED || words.startsWith("Connect to the PC") || words.startsWith("The video didn't come whole")
                failedState.update { it + (key to SendFailure(words, passing, again, job.id, quality, title, lengthMs, replaces, System.currentTimeMillis())) }
            }
        }
        running[key] = work
        work.start()
    }

    /** Stops the video on its way for [key]: nothing of it is saved. */
    private fun cancel(key: String) {
        running.remove(key)?.cancel()
    }

    private fun say(key: String, words: String, fraction: Float? = null) {
        comingState.update { it + (key to Coming(words, fraction)) }
    }

    private suspend fun fetch(key: String, obsFile: String, clipId: String, job: VideoJob, quality: String, title: String, lengthMs: Long,
                              replaces: String, made: Clip?): Boolean {
        val safe = obsFile.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9 _-]"), "_") + " " + clipId.take(12)
        // every job's video has a file of its own: a new cut never writes over the old one, and projects see it came anew
        val out = File(dir(), "$safe-$quality-${job.id.replace(Regex("[^A-Za-z0-9]"), "").take(16)}.mp4")
        val me = currentCoroutineContext()[Job]
        if (!fetcher(key, job.id, quality, out)) return false
        return arrived(obsFile, clipId, job, quality, title, lengthMs, out, replaces, made) { me?.isActive == false }
    }

    /** how the video is brought over (tests have no PC) */
    internal var fetcher: suspend (key: String, jobId: String, quality: String, out: File) -> Boolean = ::fetchJob

    /** The cut [job] was made of, among those it can be: the one asked for, the booth list's, this phone's. */
    internal fun cutOf(key: String, obsFile: String, clipId: String, job: VideoJob): Clip? {
        val recs = ClipStore.recordings.value
        val listed = Booth.lists.value[obsFile]?.firstOrNull { it.id == clipId }?.let { Clip(clipId, it.fromMs, it.toMs, skips = it.skips) }
        val part = recs.firstNotNullOfOrNull { r -> r.clips.firstOrNull { it.id == clipId }?.let { r.partIn(obsFile, it) } }
        return (listOfNotNull(wantedState.value[key]?.cut) + listOfNotNull(listed, mineOf(recs, obsFile, clipId), part).map(VideoQueue::cut))
            .filter { it != Wishes.ANY && it.isNotEmpty() && VideoQueue.sameCut(job, it) }
            .firstNotNullOfOrNull { VideoQueue.clipOf(it, clipId) }
    }

    /** how a video is saved to the folder, in place of the copy at [old] when there is one (tests have no phone to do it on) */
    internal var saveCopy: (old: String, src: File, name: String) -> String? = { old, src, name ->
        (if (old.isEmpty()) SavedFiles.save(app, src, SavedFiles.VIDEOS, name, "video/mp4")
        else SavedFiles.replace(app, old, src, SavedFiles.VIDEOS, name, "video/mp4"))?.toString()
    }
    internal var folderWords: (String?) -> String = { uri ->
        if (uri == null) SavedFiles.where(app, SavedFiles.VIDEOS) else SavedFiles.wordsFor(app, uri, SavedFiles.VIDEOS)
    }

    /**
     * The video of [job] is here whole, in [out]: it is saved to the folder and becomes the clip's video. One it replaces stays
     * until that is done; what was put on that one is kept as a Clip Studio project. [made]: see [cutOf]. [stopped]: the video
     * or its clip was deleted meanwhile, and nothing of this one is kept.
     */
    internal fun arrived(obsFile: String, clipId: String, job: VideoJob, quality: String, title: String, lengthMs: Long, out: File,
                         replaces: String, made: Clip?, stopped: () -> Boolean = { false }): Boolean {
        val key = "$obsFile|$clipId"
        // the file is named by its picture's true size, 1080p, 720p, 480p (not "full")
        val size = qualityOf(out, if (quality != "full") "${quality}p" else job.video?.let { VideoSizes.name(it.short) } ?: "Original")
        val name = (title.ifBlank { "Clip" } + " · " + size + ".mp4").replace(Regex("[\\\\/:*?\"<>|]"), "_")
        say(key, "Saving to ${folderWords(null)}")
        val olds = listOfNotNull(key, replaces.ifEmpty { null }).distinct().mapNotNull { videosState.value[it] ?: lost[it] }
        val old = olds.firstOrNull()
        val recs = ClipStore.recordings.value
        olds.forEach { o ->
            val r = recs.firstOrNull { r -> o.obsFile in r.obsFiles() && r.clips.any { it.id == o.clipId } } ?: recs.firstOrNull { r -> r.clips.any { it.id == o.clipId } }
            if (r != null) dev.sharptalons.obsdirector.ui.keepWork(r, r.clips.first { it.id == o.clipId }, o)
        }
        fun dropOwn() { if (olds.none { it.path == out.path }) out.delete() }
        if (stopped()) { dropOwn(); return false }
        val uri = saveCopy(old?.savedUri.orEmpty(), out, name)
        if (uri == null && old != null) {
            dropOwn()
            Director.toast("Couldn't update the video: it couldn't be saved to your folder. The old one is kept.")
            return false
        }
        // the clip as the video has it: the job's cut, else as the booth list or the phone has it now
        val clip = made ?: Booth.lists.value[obsFile]?.firstOrNull { it.id == clipId }?.let { Clip(clipId, it.fromMs, it.toMs, skips = it.skips) }
            ?: recs.firstNotNullOfOrNull { r -> r.clips.firstOrNull { it.id == clipId }?.let { r.partIn(obsFile, it) } }
        val v = PhoneVideo(obsFile, clipId, job.id, job.sig, quality, out.path, uri.orEmpty(), name,
            out.length(), System.currentTimeMillis(), lengthMs,
            fromMs = clip?.startMs ?: 0, toMs = clip?.endMs ?: 0, skips = clip?.cleanSkips() ?: emptyList(), size = size)
        // one step with [delete], which may have come while it was saved (locked in the order [put] locks)
        val kept = synchronized(SavedFiles.lock) { synchronized(this) {
            if (stopped()) return@synchronized false
            // of another OBS file: its projects go over to the new one, in that file's times
            for (o in olds.filter { it.key != key }) {
                val r = recs.firstOrNull { r -> r.clips.any { it.id == o.clipId } } ?: continue
                fun offset(file: String) = r.obsSpans().firstOrNull { it.file == file }?.let { it.obsStartMs - it.fromMs }
                val to = offset(obsFile)
                val from = offset(o.obsFile)
                StudioProjects.move(o.key, key, if (to != null && from != null) to - from else 0)
            }
            // the old working files go before the new video is shown, so a project never takes them for still there
            olds.forEachIndexed { i, o ->
                deleteFiles(if (o.path == out.path) o.copy(path = "") else o) { StudioProjects.usedFiles() }
                // (the first one's saved copy was replaced above)
                if (i > 0) scope.launch { deleteSaved(o.savedUri) }
            }
            val gone = olds.map { it.key }.filter { it != key }
            gone.forEach { lost.remove(it) }
            videosState.update { it - gone.toSet() }
            keep(v)
            true
        } }
        if (!kept) {
            dropOwn()
            uri?.let { scope.launch { deleteSaved(it) } }
            return false
        }
        setAsked(clipId, null)
        // that may have made the room something waits for
        retry()
        Director.toast(if (uri != null) "Saved to ${folderWords(uri)}." else "On this phone. It couldn't be saved to your folder.")
        return true
    }

    private fun sorry(key: String, words: String) {
        lastWords[key] = words
        Director.toast(words)
    }

    /** Brings the video of PC job [jobId] into [out] (waiting for the PC's 720p copy if asked for); true when it came whole. */
    suspend fun fetchJob(key: String, jobId: String, quality: String, out: File): Boolean {
        say(key, "Asking the PC")
        var ask = jobId
        val deadline = System.currentTimeMillis() + 60 * 60 * 1000
        while (true) {
            val res = Director.rpc("video.fetch", mapOf("job" to JsonPrimitive(jobId), "quality" to JsonPrimitive(quality)))
                ?: run { sorry(key, "Connect to the PC first."); return false }
            if (!res.ok()) {
                sorry(key, when (res["error"]?.jsonPrimitive?.content) {
                    "not_controller", "no_controller" -> "Only the controller can get video from the PC."
                    "not_ready" -> "The video isn't made yet."
                    "unknown_job" -> "The PC doesn't have this video any more. Extract it again."
                    else -> "Couldn't get the video. Try again."
                })
                return false
            }
            val d = res.data() ?: return false
            if (d["state"]?.jsonPrimitive?.content == "making") {
                // the PC makes the 720p copy first; wait for it, then ask again
                ask = d["job"]?.jsonPrimitive?.content ?: ask
                while (true) {
                    if (System.currentTimeMillis() > deadline) { sorry(key, "The phone copy is taking too long. Try again later."); return false }
                    val j = Booth.jobs.value.firstOrNull { it.id == ask }
                    when {
                        j == null -> say(key, "The PC is making a phone copy")
                        j.state == "done" -> break
                        j.state == "failed" || j.state == "cancelled" -> { sorry(key, Booth.failedWords(j, "The PC couldn't make the phone copy.", key.substringBeforeLast('|'), key.substringAfterLast('|'))); return false }
                        j.state == "cutting" -> say(key, "Phone copy ${(j.progress * 100).toInt()}%", j.progress.toFloat())
                        else -> say(key, "The PC is making a phone copy")
                    }
                    delay(1500)
                }
                continue
            }
            val token = d["token"]?.jsonPrimitive?.content ?: return false
            val port = d["port"]?.jsonPrimitive?.content?.toIntOrNull() ?: 4470
            val size = d["size"]?.jsonPrimitive?.longOrNull ?: -1
            val me = currentCoroutineContext()[Job]
            if (!download(key, Director.pcAddress(), port, "/video/$token", out, size) { me?.isActive == false }) {
                // stopped because it was deleted: nothing to say
                currentCoroutineContext().ensureActive()
                sorry(key, "The video didn't come whole. Try again.")
                return false
            }
            return true
        }
    }

    /** Clears what a video on its way was doing. */
    fun quiet(key: String) { comingState.value = comingState.value - key }

    /** Says what a change to a video is doing, on its clip's card. */
    fun tell(key: String, words: String, fraction: Float? = null) = say(key, words, fraction)

    /** A file in the app's own video folder. */
    fun workFile(name: String): File = File(dir(), name)

    /** Puts [v] in place of the video with its key, and keeps the list. */
    fun put(v: PhoneVideo) {
        // seen at once; the rest off the main thread, as it waits its turn while a file is being copied
        videosState.update { it + (v.key to v) }
        scope.launch {
            synchronized(SavedFiles.lock) {
                videosState.update { all -> all[v.key]?.let { all + (v.key to it.copy(savedUri = SavedFiles.current(it.savedUri))) } ?: all }
                save()
            }
        }
    }

    /** [v] in the list, its saved copy by the address it has now (it may have moved to the main folder meanwhile). */
    private fun keep(v: PhoneVideo) {
        synchronized(SavedFiles.lock) {
            val now = v.copy(savedUri = SavedFiles.current(v.savedUri))
            videosState.update { it + (now.key to now) }
            lost.remove(now.key)
            save()
        }
    }

    /** The saved copies at [from] are at [to] now; false when that couldn't be written down. */
    internal fun moved(from: List<String>, to: String): Boolean {
        lost.values.filter { it.savedUri in from }.forEach { lost[it.key] = it.copy(savedUri = to) }
        videosState.update { all -> all.mapValues { (_, v) -> if (v.savedUri in from) v.copy(savedUri = to) else v } }
        return save()
    }

    /** Where every video's saved copy is, also those whose working file is gone. */
    internal fun savedAddresses(): List<String> = (videosState.value.values + lost.values).map { it.savedUri }

    /** Deletes a video file the list doesn't know, as asked. */
    fun deleteUnlisted(address: String) {
        unlistedState.update { all -> all.filter { it.address != address } }
        scope.launch { SavedFiles.delete(app, address) }
    }

    /** Deletes a clip's video from the phone, and from OBS Director › Videos. */
    @Synchronized
    fun delete(key: String) {
        // what is on its way for it, or to replace it, is stopped
        cancel(key)
        wantedState.value.filterValues { it.replaces == key }.keys.forEach(::cancel)
        val v = videosState.value[key] ?: lost[key] ?: return
        videosState.update { it - key }
        lost.remove(key)
        remove(v)
        save()
        // an update under way goes with the video it was to replace
        wantedState.value.filterValues { it.replaces == key }.keys.forEach(::forget)
    }

    /** The clips of every video in the list, whose projects stay. */
    internal fun clipIds(): Set<String> = (videosState.value.values + lost.values).map { it.clipId }.toSet()

    /** Puts a new working copy in place of the clip's video (Clip Studio saves over it). */
    fun replace(key: String, newFile: File, lengthMs: Long) {
        val v = videosState.value[key] ?: return
        scope.launch {
            val target = File(v.path)
            withContext(Dispatchers.IO) { newFile.copyTo(target, overwrite = true) }
            SavedFiles.delete(app, v.savedUri)
        // that may have made the room something waits for
        retry()
            val uri = SavedFiles.save(app, target, SavedFiles.VIDEOS, v.name.ifBlank { target.name }, "video/mp4")
            keep(v.copy(savedUri = uri?.toString() ?: "", bytes = target.length(),
                savedAt = System.currentTimeMillis(), lengthMs = lengthMs))
        }
    }

    /**
     * Deletes [v]'s file and its hidden copies, and the photos put over it that are not in [used] (what Clip Studio's
     * projects use).
     */
    internal fun deleteFiles(v: PhoneVideo, used: () -> Set<String>) {
        listOf(v.path, v.original, v.base).filter { it.isNotEmpty() }.forEach { File(it).delete() }
        if (v.photos.isEmpty()) return
        val keep = used()
        v.photos.map { it.path }.filter { it.isNotEmpty() && it !in keep }.forEach { File(it).delete() }
    }

    /** The photos copied in for videos, and those a video on this phone has over it; empty both when the list wasn't read. */
    fun photoFiles(): Pair<List<File>, Set<String>> =
        if (!listRead) emptyList<File>() to emptySet()
        else dir().listFiles { f -> f.name.startsWith("photo-") }.orEmpty().toList() to (videosState.value.values + lost.values).flatMap { v -> v.photos.map { it.path } }.toSet()

    private fun remove(v: PhoneVideo) {
        File(v.path).delete()
        scope.launch { deleteFiles(v) { StudioProjects.usedFiles() } }
        // off the main thread: it waits its turn while files are being moved
        scope.launch { deleteSaved(v.savedUri) }
    }

    /** A plain GET from the PC's web port into [out], saying how far it is; true when it came whole. */
    internal fun download(key: String, ip: String, port: Int, path: String, out: File, expected: Long, stopped: () -> Boolean): Boolean = runCatching {
        val part = File(out.path + ".part")
        java.net.Socket().use { sock ->
            sock.connect(java.net.InetSocketAddress(ip, port), 5000)
            sock.soTimeout = 30_000
            sock.getOutputStream().apply {
                write("GET $path HTTP/1.1\r\nHost: $ip:$port\r\nConnection: close\r\n\r\n".toByteArray())
                flush()
            }
            val input = java.io.BufferedInputStream(sock.getInputStream(), 1 shl 16)
            fun line(): String {
                val sb = StringBuilder()
                while (true) { val b = input.read(); if (b < 0 || b == '\n'.code) break; if (b != '\r'.code) sb.append(b.toChar()) }
                return sb.toString()
            }
            check(line().split(' ').getOrNull(1) == "200") { "not found" }
            var length = expected
            while (true) {
                val h = line()
                if (h.isEmpty()) break
                if (h.lowercase().startsWith("content-length:")) length = h.substringAfter(':').trim().toLongOrNull() ?: length
            }
            var got = 0L
            var lastSaid = 0L
            part.outputStream().use { o ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    check(!stopped()) { "stopped" }
                    val n = input.read(buf)
                    if (n < 0) break
                    o.write(buf, 0, n)
                    got += n
                    val now = System.currentTimeMillis()
                    if (now - lastSaid > 250) {
                        lastSaid = now
                        if (length > 0) say(key, "Coming to the phone · ${(got * 100 / length).toInt()}%", got.toFloat() / length)
                        else say(key, "Coming to the phone · ${got / 1_000_000} MB")
                    }
                }
            }
            check(length <= 0 || got == length) { "cut short" }
            out.delete()
            check(part.renameTo(out)) { "rename" }
        }
        true
    }.getOrElse {
        AppLog.w("video", "Video download failed: ${it.message}")
        File(out.path + ".part").delete()
        false
    }
}
