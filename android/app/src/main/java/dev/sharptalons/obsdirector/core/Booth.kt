package dev.sharptalons.obsdirector.core

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import dev.sharptalons.obsdirector.net.ok
import dev.sharptalons.obsdirector.service.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** One clip of a recording's booth list, kept on the PC (docs/PROTOCOL.md, "Booth list"). Times are in the recording file. */
data class BoothClip(
    val id: String,
    /** its number on the list, given by the PC so numbers never clash */
    val n: Int,
    val fromMs: Long,
    val toMs: Long,
    val skips: List<Skip>,
    val title: String,
    val tags: List<String>,
    val by: String,
    val byId: String,
    /** official, suggested, hidden, dismissed */
    val state: String,
    val sig: String,
    /** changed by the one who made it after the controller accepted it */
    val edited: Boolean,
    /** joined into another clip (Join): that clip's id */
    val joinedInto: String,
) {
    val keptMs: Long get() = (toMs - fromMs) - skips.sumOf { it.toMs - it.fromMs }
    val name: String get() = "Clip $n" + if (title.isNotBlank()) " – $title" else ""
}

/** A clip that overlaps another on the list, by [ms]; [duplicate] when they share 80% or more of the shorter one. */
data class Overlap(val other: BoothClip, val ms: Long, val duplicate: Boolean)

/** A video Clip Cutter is making, or made, on the PC. */
data class VideoJob(
    val id: String,
    val file: String,
    val clipId: String,
    val n: Int,
    val title: String,
    val by: String,
    val sig: String,
    /** waiting, cutting, checking, done, failed, missing, paused, cancelled */
    val state: String,
    val progress: Double,
    val output: String,
    val error: String,
    val created: Long,
    /** "" for a clip's video; "piece" (a missing part) or "phone" (a smaller copy for a phone) */
    val kind: String = "",
    /** where the person put it in the PC app's list, if they moved it */
    val order: Int? = null,
    /** the picture, once the PC has measured it: of the recording while the job waits, of the video itself when done */
    val video: VideoInfo? = null,
    /** a phone copy's size ("720" lines) */
    val height: Int = 0,
    /** why it failed, in one of the PC's words (disk_full, …); "" from an older PC */
    val errorCode: String = "",
    /** what of the clip is not in the recording (its place in the recording), and the PC's plain sentence about it; empty when nothing is */
    val missing: List<Skip> = emptyList(),
    val warning: String = "",
    /** the technical words about a failure */
    val detail: String = "",
    /** why it is "missing": "video" when a video that was made has been deleted or moved since; else "" */
    val reason: String = "",
    /** when the PC last wrote its word on it: for a finished one, when it was done (0: not said) */
    val doneAt: Long = 0,
) {
    val done: Boolean get() = state == "done"
}

/**
 * The PC app: whether it is open, and whether it holds its list (paused by hand, or while OBS streams). [waitsFor] is
 * "stream" while it holds it because OBS streams; "" otherwise, and from a PC that doesn't say.
 */
data class PcApp(val running: Boolean, val paused: Boolean, val waitsFor: String = "") {
    val waitsForStream get() = waitsFor == "stream"
}

/** Someone asked for a clip's video; it waits for the controller. */
data class VideoRequest(val rid: String, val file: String, val clip: BoothClip, val by: String, val at: Long)

/**
 * The booth's side of clipping with several devices: each recording's official clip list on the
 * PC, suggestions to it, and the real videos Clip Cutter makes on the PC. Only the controller
 * (the device the PC chose) adds to the list directly or accepts others' clips; the others
 * suggest. Plugins before 0.18 know none of this, and the app then works as before.
 */
object Booth {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val listsState = MutableStateFlow<Map<String, List<BoothClip>>>(emptyMap())
    /** recording file -> its booth list, as far as this phone has seen it */
    val lists: StateFlow<Map<String, List<BoothClip>>> get() = listsState
    private val jobsState = MutableStateFlow<List<VideoJob>>(emptyList())
    /** the PC's jobs, and what this phone has just asked for that the PC's list doesn't show yet */
    val jobs: StateFlow<List<VideoJob>> get() = jobsState
    private val appState = MutableStateFlow<PcApp?>(null)
    /** null when the PC doesn't say (before 0.34) */
    val app: StateFlow<PcApp?> get() = appState
    /** the PC never queues one video twice (0.34) */
    private val onceState = MutableStateFlow(false)
    private val ordersState = MutableStateFlow(false)
    /** the PC can be given the order of its videos (video.order) */
    val canOrder: StateFlow<Boolean> get() = ordersState

    /** The PC takes its waiting videos in this order. Null when it did; else what to say. */
    suspend fun setOrder(ids: List<String>): String? {
        val res = send("video.order", mapOf("ids" to JsonArray(ids.map(::JsonPrimitive)))) ?: return "Connect to the PC first."
        if (take(res) != null) return null
        // no answer may mean it got there: the PC's list is asked for either way
        take(send("video.list", emptyMap()))
        return QueueOrder.refused(res.err())
    }

    // the list as the PC last gave it; what was asked and isn't answered yet; the clips with a request on its way
    private var theirs: List<VideoJob> = emptyList()
    private val asked = LinkedHashMap<String, VideoJob>()
    private val sending = HashSet<String>()
    /** each asked clip's jobs the PC's list already had when it was asked for: another one there is the answer to it */
    private val before = HashMap<String, Set<String>>()

    private val failedNews = FailedNews(scope)

    private val listedState = MutableStateFlow(false)
    /** the PC's job list has come on this connection: nothing acts on one from before */
    val listed: StateFlow<Boolean> get() = listedState

    private fun publish() {
        // the list shows what was asked for: the PC's own job takes the mark's place
        asked.entries.removeAll { (key, mark) ->
            key !in sending && theirs.any { it.file == mark.file && it.clipId == mark.clipId && it.kind.isEmpty() && it.id !in before[key].orEmpty() }
        }
        jobsState.value = theirs + asked.values
    }
    private fun setJobs(list: List<VideoJob>) = synchronized(asked) { theirs = list; publish() }
    /**
     * The PC's whole list. The first of a connection settles what was asked before it: a mark whose request isn't on its way
     * and whose job isn't there never reached the PC.
     */
    private fun list(jobs: List<VideoJob>) = synchronized(asked) {
        if (!listedState.value) asked.keys.retainAll(sending)
        theirs = jobs
        publish()
        listedState.value = true
        failedNews.look(jobs)
    }
    /** A new connection or a lost one: the list from before says nothing now. What was asked stays until the new one comes. */
    private fun stale() = synchronized(asked) { listedState.value = false; theirs = emptyList(); publish() }
    private suspend fun refresh(): List<VideoJob>? = take(Director.rpc("video.list", emptyMap()))

    /** What video.list answered, taken in; the jobs, or null when it gave none. */
    private fun take(res: JsonObject?): List<VideoJob>? {
        val d = res?.takeIf { it.ok() }?.data() ?: return null
        val jobs = parseJobs(d["jobs"] ?: return null)
        list(jobs)
        parseApp(d["app"])?.let { appState.value = it }
        d["requests"]?.let { requestsState.value = parseRequests(it) }
        d["approval"]?.jsonPrimitive?.booleanOrNull?.let { approvalState.value = it }
        return jobs
    }
    private val requestsState = MutableStateFlow<List<VideoRequest>>(emptyList())
    /** requests waiting for the controller's yes or no */
    val requests: StateFlow<List<VideoRequest>> get() = requestsState
    private val approvalState = MutableStateFlow(true)
    /** others' requests for a video wait for the controller (on by default) */
    val approval: StateFlow<Boolean> get() = approvalState
    private val availableState = MutableStateFlow(false)
    /** what this connection's welcome said of the booth list; null while there is none: lost, or not yet welcomed */
    @Volatile private var cutterSaid: Boolean? = null
    val welcomed: Boolean get() = cutterSaid != null
    /** the PC's plugin has the booth list and Clip Cutter (0.18 on) */
    val available: StateFlow<Boolean> get() = availableState

    /** what was last offered of each clip, so only changes go again */
    private val sentSuggest = HashMap<String, Int>()

    fun init() {
        pictureStore()?.let { f -> runCatching { picturesState.value = Json.decodeFromString<Map<String, VideoInfo>>(f.readText()) } }
        scope.launch { suggestLoop() }
    }

    private val picturesState = MutableStateFlow<Map<String, VideoInfo>>(emptyMap())
    /** each recording's picture, as the PC measured it; kept, so a clip list shared later has the right frame rate */
    val pictures: StateFlow<Map<String, VideoInfo>> get() = picturesState
    private fun pictureStore() = runCatching { java.io.File(Director.appContext().filesDir, "pictures.json") }.getOrNull()

    fun onWelcome(info: JsonObject) {
        // the old list goes before anything is told the booth is there
        stale()
        availableState.value = info["cutter"]?.jsonPrimitive?.booleanOrNull == true
        cutterSaid = availableState.value
        onceState.value = info["videoOnce"]?.jsonPrimitive?.booleanOrNull == true
        ordersState.value = info["videoOrder"]?.jsonPrimitive?.booleanOrNull == true
        appState.value = null
        approvalState.value = info["videoApproval"]?.jsonPrimitive?.booleanOrNull ?: true
        synchronized(sentSuggest) { sentSuggest.clear() }
        if (!availableState.value) { synchronized(asked) { asked.clear(); publish() }; requestsState.value = emptyList(); return }
        scope.launch { refresh() }
    }

    fun onLost() {
        cutterSaid = null
        availableState.value = false
        stale()
    }

    /** list.changed, video.requests, video.jobs, video.ready, video.settings */
    fun onEvent(name: String, d: JsonObject): Boolean {
        when (name) {
            "list.changed" -> {
                putList(d)
                // accepted, joined or put aside: the lists beside the recording follow
                d["file"]?.jsonPrimitive?.content?.let { f -> listsState.value[f]?.let { Director.writeOfficial(f, it) } }
            }
            "video.requests" -> {
                val before = requestsState.value.map { it.rid }.toSet()
                requestsState.value = parseRequests(d["requests"] ?: return true)
                // the controller hears of each new one, also with the app in the background
                if (Director.canSendClipList.value) requestsState.value.filter { it.rid !in before }.forEach { q ->
                    Notifier.video(Director.appContext(), "${q.by.ifBlank { "Someone" }} asks for a video",
                        "${q.clip.name}. Approve it in Recordings.", open = q.file + "|" + q.clip.id)
                }
            }
            "video.jobs" -> {
                parseApp(d["app"])?.let { appState.value = it }
                list(parseJobs(d["jobs"] ?: return true))
            }
            "video.settings" -> d["approval"]?.jsonPrimitive?.booleanOrNull?.let { approvalState.value = it }
            "video.ready" -> {
                val job = parseJob(d) ?: return true
                synchronized(asked) { setJobs(theirs.filter { it.id != job.id } + job) }
                failedNews.seen(job)
                // everyone hears of videos: the one who asked, and the controller who looks after them
                val mine = job.by == Prefs.settings.value.deviceName
                // a clip's own video only: a phone copy or a missing piece is on its way to somewhere already
                if (job.kind.isEmpty() && (mine || Director.canSendClipList.value)) {
                    val what = "Video ready: " + videoName(job, ownNumber(ClipStore.recordings.value, job.clipId))
                    // both lead to the clip's info, where Download is
                    val clip = job.file + "|" + job.clipId
                    // what of the clip the video lacks, in the PC's words
                    val gap = job.warning.ifBlank {
                        // nothing from the PC, but it may only have been asked for the recorded part
                        dev.sharptalons.obsdirector.ui.unrecordedWords(dev.sharptalons.obsdirector.ui.unrecordedNow(job.file, job.clipId, job)).orEmpty()
                    }
                    val lacks = if (gap.isBlank()) "" else " $gap"
                    val on = Director.pc.value?.name ?: "the PC"
                    Director.toast("$what · on $on" + if (lacks.isEmpty()) "" else ".$lacks", open = "$clip|info")
                    Notifier.video(Director.appContext(), what, "Saved on $on in Videos › OBS Director.$lacks", open = "$clip|info",
                        download = if (Director.canSendClipList.value) "$clip|download" else null)
                }
            }
            else -> return false
        }
        return true
    }

    /** Loads a recording's booth list from the PC (the OBS recording sheet asks when it opens). */
    fun load(file: String) {
        scope.launch { fetch(file) }
    }

    /** As [load], waited for. */
    suspend fun fetch(file: String) {
        if (!availableState.value) return
        val res = Director.rpc("list.get", mapOf("file" to JsonPrimitive(file))) ?: return
        if (res.ok()) res.data()?.let { putList(it) }
    }

    /** Asks the PC again for its videos and the booth lists of [files]; false when any of it got no answer. */
    suspend fun refreshAll(files: List<String>): Boolean = coroutineScope {
        if (!availableState.value) return@coroutineScope true
        val videos = async { Director.rpc("video.list", emptyMap()).also { take(it) } }
        val lists = files.map { f -> async { Director.rpc("list.get", mapOf("file" to JsonPrimitive(f))).also { res -> if (res?.ok() == true) res.data()?.let { putList(it) } } } }
        (lists + videos).awaitAll().all { it != null && it.err() !in Director.NO_ANSWER }
    }

    /** The controller's own clips of [file] go onto its booth list, all of them (the PC takes off the ones it no longer has). */
    suspend fun sync(file: String, clips: List<Clip>): BoothAnswer {
        // "no booth list" only when this PC has said so: a lost link says nothing about it
        when (cutterSaid) { null -> return BoothAnswer.Failed("disconnected"); false -> return BoothAnswer.NoBooth; true -> {} }
        val res = Director.rpc("list.sync", mapOf("file" to JsonPrimitive(file), "clips" to JsonArray(clips.map { clipJson(it) })))
        return boothAnswer(res) { d ->
            if (d["clips"] !is JsonArray) return@boothAnswer null
            putList(d)
            listsState.value[file]?.let(Director::officialView)
        }
    }

    /**
     * Clips offered before (or every clip, when Settings say Automatically) go again when they
     * change, and on reconnecting: so the booth has the latest times, also after it accepted them.
     * The controller's own clips go by [sync] instead.
     */
    @OptIn(FlowPreview::class)
    private suspend fun suggestLoop() {
        combine(ClipStore.recordings, availableState, Prefs.settings, Director.canSendClipList) { recs, ok, s, controller ->
            if (ok && !controller) recs to s.suggestAuto else null
        }.debounce(2000).collect { pair ->
            val (recs, auto) = pair ?: return@collect
            if (Director.listsHeld()) return@collect
            for (r in recs) for (f in r.obsFiles()) {
                val inFile = r.forObsFile(f).clips
                for (fc in inFile) {
                    val own = r.clips.firstOrNull { it.id == fc.id } ?: continue
                    if (!own.suggested && !auto) continue
                    val key = "$f:${fc.id}"
                    if (synchronized(sentSuggest) { sentSuggest[key] } == sigOf(fc)) continue
                    val res = Director.rpc("list.suggest", mapOf("file" to JsonPrimitive(f), "clip" to clipJson(fc))) ?: return@collect
                    if (res.ok()) {
                        synchronized(sentSuggest) { sentSuggest[key] = sigOf(fc) }
                        res.data()?.let { putList(it) }
                        if (!own.suggested) ClipStore.updateClip(r.file, own.copy(suggested = true))
                    } else synchronized(sentSuggest) { sentSuggest[key] = sigOf(fc) } // refused (e.g. too short): not again until it changes
                }
            }
        }
    }

    /** Recording [file]'s clips moved by lining up alone ([Moved]): what was offered with the old times isn't offered again. */
    internal fun moved(file: String, was: List<Clip>, now: List<Clip>) {
        for (c in now) {
            val old = was.firstOrNull { it.id == c.id } ?: continue
            if (!Moved.near(VideoQueue.cut(old), VideoQueue.cut(c))) continue
            val key = "$file:${c.id}"
            synchronized(sentSuggest) { if (sentSuggest[key] == sigOf(old)) sentSuggest[key] = sigOf(c) }
        }
    }

    /** controller: official (accept), dismissed (no), hidden (Keep only the other one), removed */
    fun setState(file: String, id: String, state: String, done: String? = null) = call("list.set",
        mapOf("file" to JsonPrimitive(file), "id" to JsonPrimitive(id), "state" to JsonPrimitive(state)), done) { putList(it) }

    /** controller: one clip from the first's start to the last's end */
    fun join(file: String, ids: List<String>) = call("list.join",
        mapOf("file" to JsonPrimitive(file), "ids" to JsonArray(ids.map { JsonPrimitive(it) })), "Joined into one clip.") { putList(it) }

    /**
     * Asks the PC to extract the video of a clip on the booth list ([clipId]), or of this phone's own clip that isn't on it
     * ([personal]); [fileClip] is the clip in file times either way. From the tap on, the clip counts as asked for: a second
     * tap sends nothing while its video is still to come. The controller's own clip is cut as this phone has it: the booth
     * list takes its times first when it has others. [update]: the video on this phone that the new one replaces.
     * [quiet]: the app asks by itself (the clip was cut anew), so nothing is said. False when nothing could be asked now.
     */
    fun requestVideo(file: String, clipId: String, fileClip: Clip, personal: Boolean, update: PhoneVideo? = null, quiet: Boolean = false): Boolean {
        fun say(words: String) { if (!quiet) Director.toast(words) }
        // nothing is counted as asked for that can't go out
        if (Director.link.value != LinkState.CONNECTED) { say("Connect to the PC first."); return false }
        val key = "$file|$clipId"
        val recs = ClipStore.recordings.value
        val own = if (!Director.canSendClipList.value) null else ClipLists.of(recs, file).firstOrNull { it.id == clipId }
            ?: recs.firstNotNullOfOrNull { r -> r.clips.firstOrNull { it.id == clipId }?.let { r.partIn(file, it) } }
        // the cut the PC will make: of a clip on the booth list the list's (which takes this phone's first), else this one
        val onList = listsState.value[file]?.firstOrNull { it.id == clipId }
        val listed = onList?.takeIf { own != null || !personal }
        val moved = own != null && listed != null && listDiffers(listed, own)
        val cut = when {
            moved -> VideoQueue.cut(own!!)
            listed != null -> VideoQueue.cut(Clip(listed.id, listed.fromMs, listed.toMs, skips = listed.skips))
            else -> VideoQueue.cut(fileClip)
        }
        val title = if (listed != null && !moved) listed.title else (own ?: fileClip).label.trim()
        // a listener's request waits for the controller: one is enough
        if (requestsState.value.any { it.file == file && it.clip.id == clipId }) { say("Asked already. Waiting for the controller."); return false }
        val earlier = PhoneVideos.asked.value[clipId]
        fun wish() { if (update != null) PhoneVideos.update(file, clipId, update, cut, title.ifBlank { update.name.substringBeforeLast(" · ") }, (own ?: fileClip).keptMs) }
        synchronized(asked) {
            if (key in sending) return false
            val had = VideoQueue.active(theirs + asked.values, file, clipId, cut)
            if (had != null) {
                wish()
                PhoneVideos.askedAgain(file, clipId, cut)
                PhoneVideos.noteAsked(file, clipId, cut)
                say(if (update != null) UPDATING else if (appState.value?.waitsForStream == true) askedWords(true, appState.value, null) else "Already in the queue.")
                return true
            }
            sending += key
            before[key] = theirs.filter { it.file == file && it.clipId == clipId }.map { it.id }.toSet()
            asked[key] = VideoJob("asked:$key", file, clipId, fileClip.number, title, Prefs.settings.value.deviceName, VideoQueue.signature(cut, title),
                "waiting", 0.0, "", "", System.currentTimeMillis())
            publish()
        }
        wish()
        PhoneVideos.noteAsked(file, clipId, cut)
        /** Nothing went out: it isn't counted as asked for, and no video is waited for. [lost]: the PC didn't answer. */
        fun drop(words: String, lost: Boolean) {
            synchronized(asked) { sending -= key; asked -= key; publish() }
            if (update != null) PhoneVideos.dontFetch(file, clipId)
            // the app's own asking is due again after a lost connection; a refusal isn't asked twice
            if (!quiet || lost) PhoneVideos.setAsked(clipId, earlier)
            say(words)
        }
        val args = mutableMapOf<String, JsonElement>("file" to JsonPrimitive(file), "clipId" to JsonPrimitive(clipId), "when" to JsonPrimitive("now"))
        if (personal) args["clip"] = clipJson(fileClip)
        scope.launch {
            // the PC cuts a listed clip by the list's times, so those are brought up to this phone's first
            if (own != null) {
                if (listsState.value[file] == null) {
                    val res = send("list.get", mapOf("file" to JsonPrimitive(file)))
                    val d = res?.takeIf { it.ok() }?.data() ?: return@launch drop(if (res == null) "Connect to the PC first." else words(res.err()), res == null)
                    putList(d)
                }
                if (listsState.value[file]?.firstOrNull { it.id == clipId }?.let { listDiffers(it, own) } == true) {
                    val res = send("list.suggest", mapOf("file" to JsonPrimitive(file), "clip" to clipJson(own)))
                    val d = res?.takeIf { it.ok() }?.data() ?: return@launch drop(if (res == null) "Connect to the PC first." else words(res.err()), res == null)
                    putList(d)
                }
            }
            PhoneVideos.askedAgain(file, clipId, cut)
            // a PC app that doesn't see to it itself: its own list is read first, for a job another phone, or this one before
            // a restart, already asked for
            if (!onceState.value) {
                val res = send("video.list", emptyMap())
                val jobs = take(res)
                if (jobs == null) return@launch drop(if (res == null) "Connect to the PC first." else "Couldn't see the PC's queue. Try again.", res == null)
                if (VideoQueue.active(jobs, file, clipId, cut) != null) {
                    synchronized(asked) { sending -= key; asked -= key; publish() }
                    say(if (update != null) UPDATING else "Already in the queue.")
                    return@launch
                }
            }
            val res = send("video.request", args)
            val d = res?.takeIf { it.ok() }?.data()
            val job = d?.get("job")?.let { parseJob(it) }
            // no answer at all: the request may have got through, so it stays asked for until a list says
            val unanswered = res == null || res.err() == "disconnected" || res.err() == "timeout"
            // waiting for the controller's yes: shown as such from now, not from the next event
            d?.get("request")?.let { r -> parseRequests(JsonArray(listOf(r))).firstOrNull() }?.let { r ->
                requestsState.value = requestsState.value.filter { it.rid != r.rid } + r
            }
            synchronized(asked) {
                sending -= key
                // taken, with no job in the answer: it stays asked for until the list shows one (refused, or waiting for
                // the controller's yes: nothing is queued)
                if (!unanswered && (job != null || d == null || d["state"]?.jsonPrimitive?.content == "waiting_approval")) asked -= key
                if (job != null) theirs = theirs.filter { it.id != job.id } + job
                publish()
            }
            job?.let { failedNews.seen(it) }
            if (unanswered && Director.link.value == LinkState.CONNECTED) refresh()
            // what of the clip was never recorded is said with it: not every place that asks shows it
            val missing = ClipStore.recordings.value.firstNotNullOfOrNull { r -> r.clips.firstOrNull { it.id == clipId }?.let { dev.sharptalons.obsdirector.ui.notRecordedNow(r, it) } }
            // refused: nothing is coming (with no answer at all it may have got through, and the wish stays)
            if (update != null && d == null && !unanswered) PhoneVideos.dontFetch(file, clipId)
            say(when {
                res == null -> "Connect to the PC first."
                d == null -> words(res.err())
                update != null -> UPDATING
                d["state"]?.jsonPrimitive?.content == "waiting_approval" -> listOfNotNull("Asked. The video is made once the controller says yes.", missing).joinToString(" ")
                else -> askedWords(d["already"]?.jsonPrimitive?.booleanOrNull == true, appState.value, missing)
            })
        }
        return true
    }

    internal const val UPDATING = "Updating the video. The new one replaces it when it's ready."

    /** how a command goes to the PC (tests have none) */
    internal var send: suspend (String, Map<String, JsonElement>) -> JsonObject? = { cmd, args -> Director.rpc(cmd, args) }

    /** Whether the booth list cuts clip [b] otherwise than [own], this phone's: a move by lining up alone ([Moved]) doesn't count. */
    private fun listDiffers(b: BoothClip, own: Clip) = !Moved.same(own.id, VideoQueue.cut(Clip(b.id, b.fromMs, b.toMs, skips = b.skips)), VideoQueue.cut(own))

    /** What is said once the PC has the request; [already]: it had it before. [missing]: what of the clip wasn't recorded. */
    internal fun askedWords(already: Boolean, app: PcApp?, missing: String?): String = listOfNotNull(when {
        app?.waitsForStream == true -> "OBS is streaming. The PC extracts this video when the stream ends."
        already || app?.paused == true || app?.running == false -> "It's in the queue."
        else -> "The PC is extracting the video."
    }, missing).joinToString(" ")

    fun decide(rid: String, approve: Boolean) = call("video.decide",
        mapOf("rid" to JsonPrimitive(rid), "approve" to JsonPrimitive(approve)), if (approve) "Approved. The PC makes the video." else "Declined.") {}

    fun setApproval(on: Boolean) = call("video.settings", mapOf("approval" to JsonPrimitive(on)),
        if (on) "Videos others ask for wait for you." else "Anyone connected can ask for videos now.") { d ->
        d["approval"]?.jsonPrimitive?.booleanOrNull?.let { approvalState.value = it }
    }

    private fun call(cmd: String, args: Map<String, JsonElement>, done: String?, then: (JsonObject) -> Unit) {
        scope.launch {
            val res = Director.rpc(cmd, args)
            if (res == null) { Director.toast("Connect to the PC first."); return@launch }
            if (!res.ok()) { Director.toast(words(res.err())); return@launch }
            then(res.data() ?: JsonObject(emptyMap()))
            if (done != null) Director.toast(done)
        }
    }

    /**
     * The PC's exact sentence about failed job [j] (it writes one when it says why in a word), else [other]. [clipId] of
     * [file] is the clip it was for: the sentence may say where that begins.
     */
    suspend fun failedWords(j: VideoJob, other: String, file: String, clipId: String): String {
        if (j.state == "cancelled" || j.errorCode.isEmpty()) return other
        fun start() = clipStartIn(ClipStore.recordings.value, listsState.value[file], file, clipId)
        if (start() == null) fetch(file)
        return dev.sharptalons.obsdirector.ui.failure(j.error, j.errorCode, j.state == "missing", start() ?: 0).line
    }

    /** the newest video of each clip of [file] */
    fun latestVideos(file: String, jobs: List<VideoJob>): Map<String, VideoJob> =
        jobs.filter { it.file == file && it.state != "cancelled" && it.kind.isEmpty() }.groupBy { it.clipId }.mapValues { (_, j) -> j.maxBy { it.created } }

    /** Overlaps among the clips still on the list (official and suggested). */
    fun overlaps(clips: List<BoothClip>): Map<String, List<Overlap>> {
        val live = clips.filter { it.state == "official" || it.state == "suggested" }
        val out = HashMap<String, MutableList<Overlap>>()
        for (i in live.indices) for (j in i + 1 until live.size) {
            val a = live[i]; val b = live[j]
            val ms = minOf(a.toMs, b.toMs) - maxOf(a.fromMs, b.fromMs)
            if (ms <= 0) continue
            // the same clip twice: most of the shorter one, and not just a small part of a long one
            val dup = ms >= 0.8 * minOf(a.toMs - a.fromMs, b.toMs - b.fromMs) && ms >= 0.5 * maxOf(a.toMs - a.fromMs, b.toMs - b.fromMs)
            out.getOrPut(a.id) { ArrayList() } += Overlap(b, ms, dup)
            out.getOrPut(b.id) { ArrayList() } += Overlap(a, ms, dup)
        }
        return out
    }

    /** The PC's word on a list or video command, in plain words. */
    fun words(code: String?): String = when (code) {
        "not_controller" -> "Only the device that controls OBS can do that."
        "no_controller" -> "Choose a controller in OBS first (Tools › OBS Director › Devices)."
        "unknown_recording" -> "The PC doesn't know this recording."
        "unknown_clip" -> "That clip isn't on the booth list any more."
        "not_yours" -> "Only the one who made this clip can change it."
        "bad_times" -> "The clip is too short or too long for a video."
        "bad_clip" -> "The PC couldn't read this clip."
        "too_many" -> "Too many clips for one recording."
        "unknown_request" -> "That request was already answered."
        "bad_state" -> "The PC didn't take that change."
        "write_failed" -> "The PC couldn't save the booth list. Check its disk."
        "unknown_command" -> "The PC's OBS Director is too old for this. Update it to 0.18 or later."
        "timeout", "not_connected" -> "No answer from the PC. Try again."
        null, "" -> "Something went wrong. Try again."
        else -> "The PC said no ($code)."
    }

    // ------------------------------------------------------------- JSON

    /** a clip (in file times) as the PC takes it */
    fun clipJson(c: Clip): JsonObject = JsonObject(mapOf(
        "id" to JsonPrimitive(c.id),
        "from" to JsonPrimitive(c.startMs),
        "to" to JsonPrimitive(c.endMs),
        "skips" to JsonArray(c.cleanSkips().map { JsonArray(listOf(JsonPrimitive(it.fromMs), JsonPrimitive(it.toMs))) }),
        "title" to JsonPrimitive(c.label.trim()),
        "tags" to JsonArray(c.tags.map { JsonPrimitive(it) }),
    ))

    private fun sigOf(c: Clip) = listOf(c.startMs, c.endMs, c.cleanSkips(), c.label.trim(), c.tags).hashCode()

    private fun putList(d: JsonObject) {
        val file = d["file"]?.jsonPrimitive?.content ?: return
        parseVideo(d["video"])?.let { v ->
            if (picturesState.value[file] != v) {
                picturesState.update { all -> (all - file + (file to v)).entries.toList().takeLast(200).associate { it.key to it.value } }
                pictureStore()?.let { f -> SafeWrite.later(f.path) { SafeWrite.text(f, Json.encodeToString(picturesState.value)) } }
            }
        }
        val clips = (d["clips"] as? JsonArray)?.mapNotNull { parseClip(it) } ?: return
        // lists asked for together can arrive together: each is added to what is there at that moment
        listsState.update { it + (file to clips.sortedBy { c -> c.fromMs }) }
    }

    private fun JsonObject.data(): JsonObject? = runCatching { this["data"]?.jsonObject }.getOrNull()
    private fun JsonObject.err(): String? = runCatching { this["error"]?.jsonPrimitive?.content }.getOrNull()
    private fun JsonObject.str(k: String) = runCatching { this[k]?.jsonPrimitive?.content }.getOrNull() ?: ""
    private fun JsonObject.long(k: String) = runCatching { this[k]?.jsonPrimitive?.longOrNull }.getOrNull() ?: 0L

    private fun skipsOf(e: JsonElement?): List<Skip> = runCatching {
        e!!.jsonArray.mapNotNull { p -> val a = p.jsonArray; Skip(a[0].jsonPrimitive.longOrNull ?: return@mapNotNull null, a[1].jsonPrimitive.longOrNull ?: return@mapNotNull null) }
    }.getOrDefault(emptyList())

    private fun parseClip(e: JsonElement): BoothClip? = runCatching {
        val o = e.jsonObject
        BoothClip(o.str("id"), o.long("n").toInt(), o.long("from"), o.long("to"), skipsOf(o["skips"]), o.str("title"),
            runCatching { o["tags"]!!.jsonArray.map { it.jsonPrimitive.content } }.getOrDefault(emptyList()),
            o.str("by"), o.str("byId"), o.str("state").ifBlank { "official" }, o.str("sig"),
            o["edited"]?.jsonPrimitive?.booleanOrNull == true, o.str("joinedInto"))
    }.getOrNull()?.takeIf { it.id.isNotBlank() }

    private fun parseJob(e: JsonElement): VideoJob? = runCatching {
        val o = e.jsonObject
        VideoJob(o.str("id"), o.str("file"), o.str("clipId"), o.long("n").toInt(), o.str("title"), o.str("by"), o.str("sig"),
            o.str("state").ifBlank { "waiting" }, o["progress"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            o.str("output"), o.str("error"), o.long("created"), o.str("kind"), o["order"]?.jsonPrimitive?.longOrNull?.toInt(),
            parseVideo(o["video"]), o.long("height").toInt(), o.str("errorCode"), parseMissing(o["missing"]), o.str("warning"), o.str("detail"), o.str("reason"), o.long("updated"))
    }.getOrNull()?.takeIf { it.id.isNotBlank() }

    private fun parseMissing(e: JsonElement?): List<Skip> = (e as? JsonArray)?.mapNotNull { p ->
        val o = p as? JsonObject ?: return@mapNotNull null
        Skip(o.long("from"), o.long("to")).takeIf { it.toMs > it.fromMs }
    }.orEmpty()

    private fun parseVideo(e: JsonElement?): VideoInfo? = runCatching {
        val o = e!!.jsonObject
        VideoInfo(o.long("w").toInt(), o.long("h").toInt(), o["fps"]?.jsonPrimitive?.doubleOrNull ?: 0.0, o.long("bytes"))
    }.getOrNull()?.takeIf { it.w > 0 && it.h > 0 }

    internal fun parseApp(e: JsonElement?): PcApp? = runCatching {
        val o = e!!.jsonObject
        PcApp(o["running"]!!.jsonPrimitive.booleanOrNull != false, o["paused"]?.jsonPrimitive?.booleanOrNull == true, o.str("waitsFor"))
    }.getOrNull()

    internal fun parseJobs(e: JsonElement): List<VideoJob> = runCatching { e.jsonArray.mapNotNull { parseJob(it) } }.getOrDefault(emptyList())

    private fun parseRequests(e: JsonElement): List<VideoRequest> = runCatching {
        e.jsonArray.mapNotNull { v ->
            val o = v.jsonObject
            val clip = parseClip(o["clip"] ?: return@mapNotNull null) ?: return@mapNotNull null
            VideoRequest(o.str("rid"), o.str("file"), clip, o.str("by"), o.long("at"))
        }
    }.getOrDefault(emptyList())
}
