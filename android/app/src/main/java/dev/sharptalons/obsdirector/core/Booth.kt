package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.net.ok
import dev.sharptalons.obsdirector.service.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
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
    /** "now", or "after" the service */
    val whenToMake: String,
    val output: String,
    val error: String,
    val created: Long,
) {
    val done: Boolean get() = state == "done"
}

/** Someone asked for a clip's video; it waits for the controller. */
data class VideoRequest(val rid: String, val file: String, val clip: BoothClip, val whenToMake: String, val by: String, val at: Long)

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
    val jobs: StateFlow<List<VideoJob>> get() = jobsState
    private val requestsState = MutableStateFlow<List<VideoRequest>>(emptyList())
    /** requests waiting for the controller's yes or no */
    val requests: StateFlow<List<VideoRequest>> get() = requestsState
    private val approvalState = MutableStateFlow(true)
    /** others' requests for a video wait for the controller (on by default) */
    val approval: StateFlow<Boolean> get() = approvalState
    private val availableState = MutableStateFlow(false)
    /** the PC's plugin has the booth list and Clip Cutter (0.18 on) */
    val available: StateFlow<Boolean> get() = availableState

    /** what was last offered of each clip, so only changes go again */
    private val sentSuggest = HashMap<String, Int>()

    fun init() {
        scope.launch { suggestLoop() }
    }

    fun onWelcome(info: JsonObject) {
        availableState.value = info["cutter"]?.jsonPrimitive?.booleanOrNull == true
        approvalState.value = info["videoApproval"]?.jsonPrimitive?.booleanOrNull ?: true
        synchronized(sentSuggest) { sentSuggest.clear() }
        if (!availableState.value) return
        scope.launch {
            val res = Director.rpc("video.list", emptyMap()) ?: return@launch
            if (!res.ok()) return@launch
            val d = res.data() ?: return@launch
            d["jobs"]?.let { jobsState.value = parseJobs(it) }
            d["requests"]?.let { requestsState.value = parseRequests(it) }
            d["approval"]?.jsonPrimitive?.booleanOrNull?.let { approvalState.value = it }
        }
    }

    fun onLost() { availableState.value = false }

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
            "video.jobs" -> jobsState.value = parseJobs(d["jobs"] ?: return true)
            "video.settings" -> d["approval"]?.jsonPrimitive?.booleanOrNull?.let { approvalState.value = it }
            "video.ready" -> {
                val job = parseJob(d) ?: return true
                jobsState.value = jobsState.value.filter { it.id != job.id } + job
                // everyone hears of videos: the one who asked, and the controller who looks after them
                val mine = job.by == Prefs.settings.value.deviceName
                if (mine || Director.canSendClipList.value) {
                    val what = "Video ready: " + job.title.ifBlank { "Clip ${job.n}" }
                    Director.toast("$what · on ${Director.pc.value?.name ?: "the PC"}")
                    Notifier.video(Director.appContext(), what, "Saved on ${Director.pc.value?.name ?: "the PC"} in Videos › OBS Director.", open = job.file + "|" + job.clipId)
                }
            }
            else -> return false
        }
        return true
    }

    /** Loads a recording's booth list from the PC (the OBS recording sheet asks when it opens). */
    fun load(file: String) {
        if (!availableState.value) return
        scope.launch {
            val res = Director.rpc("list.get", mapOf("file" to JsonPrimitive(file))) ?: return@launch
            if (res.ok()) res.data()?.let { putList(it) }
        }
    }

    /**
     * The controller's own clips of [file] go onto its booth list, all of them (the PC takes off
     * the ones it no longer has). Answers the official list, or null when the PC can't keep one.
     */
    suspend fun sync(file: String, clips: List<Clip>): List<BoothClip>? {
        if (!availableState.value) return null
        val res = Director.rpc("list.sync", mapOf("file" to JsonPrimitive(file), "clips" to JsonArray(clips.map { clipJson(it) }))) ?: return null
        if (!res.ok()) return null
        val d = res.data() ?: return null
        putList(d)
        return listsState.value[file]
    }

    /** Offers this phone's clip to the booth (Suggest to the booth). From the controller it goes straight on. */
    fun suggest(file: String, recFile: String, clip: Clip, fileClip: Clip) {
        scope.launch {
            if (!availableState.value) { Director.toast("Connect to a PC with OBS Director 0.18 or later to suggest clips."); return@launch }
            if (sendSuggest(file, fileClip)) {
                ClipStore.updateClip(recFile, clip.copy(suggested = true))
                Director.toast(if (Director.canSendClipList.value) "On the booth list." else "Suggested to the booth. The controller decides.")
            }
        }
    }

    private suspend fun sendSuggest(file: String, fileClip: Clip): Boolean {
        val res = Director.rpc("list.suggest", mapOf("file" to JsonPrimitive(file), "clip" to clipJson(fileClip)))
        if (res == null) { Director.toast("Connect to the PC to suggest it."); return false }
        if (!res.ok()) { Director.toast(words(res.err())); return false }
        res.data()?.let { putList(it) }
        synchronized(sentSuggest) { sentSuggest["$file:${fileClip.id}"] = sigOf(fileClip) }
        return true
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

    /** controller: official (accept), dismissed (no), hidden (Keep only the other one), removed */
    fun setState(file: String, id: String, state: String, done: String? = null) = call("list.set",
        mapOf("file" to JsonPrimitive(file), "id" to JsonPrimitive(id), "state" to JsonPrimitive(state)), done) { putList(it) }

    /** controller: one clip from the first's start to the last's end */
    fun join(file: String, ids: List<String>) = call("list.join",
        mapOf("file" to JsonPrimitive(file), "ids" to JsonArray(ids.map { JsonPrimitive(it) })), "Joined into one clip.") { putList(it) }

    /**
     * Asks the PC to extract the video of a clip on the booth list ([clipId]), or of this phone's
     * own clip ([personal], in file times) that isn't on it. [now] or after the service.
     */
    fun requestVideo(file: String, clipId: String, now: Boolean, personal: Clip? = null) {
        val args = mutableMapOf<String, JsonElement>("file" to JsonPrimitive(file), "clipId" to JsonPrimitive(clipId),
            "when" to JsonPrimitive(if (now) "now" else "after"))
        if (personal != null) args["clip"] = clipJson(personal)
        call("video.request", args, null) { d ->
            Director.toast(when (d["state"]?.jsonPrimitive?.content) {
                "waiting_approval" -> "Asked. The video is made once the controller says yes."
                else -> if (now) "The PC is extracting the video." else "The PC makes the video after the service."
            })
        }
    }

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

    /** the newest video of each clip of [file] */
    fun latestVideos(file: String, jobs: List<VideoJob>): Map<String, VideoJob> =
        jobs.filter { it.file == file && it.state != "cancelled" }.groupBy { it.clipId }.mapValues { (_, j) -> j.maxBy { it.created } }

    /** Overlaps among the clips still on the list (official and suggested). */
    fun overlaps(clips: List<BoothClip>): Map<String, List<Overlap>> {
        val live = clips.filter { it.state == "official" || it.state == "suggested" }
        val out = HashMap<String, MutableList<Overlap>>()
        for (i in live.indices) for (j in i + 1 until live.size) {
            val a = live[i]; val b = live[j]
            val ms = minOf(a.toMs, b.toMs) - maxOf(a.fromMs, b.fromMs)
            if (ms <= 0) continue
            val dup = ms >= 0.8 * minOf(a.toMs - a.fromMs, b.toMs - b.fromMs)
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
        "title" to JsonPrimitive(c.note.trim()),
        "tags" to JsonArray(c.tags.map { JsonPrimitive(it) }),
    ))

    private fun sigOf(c: Clip) = listOf(c.startMs, c.endMs, c.cleanSkips(), c.note.trim(), c.tags).hashCode()

    private fun putList(d: JsonObject) {
        val file = d["file"]?.jsonPrimitive?.content ?: return
        val clips = (d["clips"] as? JsonArray)?.mapNotNull { parseClip(it) } ?: return
        listsState.value = listsState.value + (file to clips.sortedBy { it.fromMs })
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
            o.str("state").ifBlank { "waiting" }, o["progress"]?.jsonPrimitive?.doubleOrNull ?: 0.0, o.str("when").ifBlank { "now" },
            o.str("output"), o.str("error"), o.long("created"))
    }.getOrNull()?.takeIf { it.id.isNotBlank() }

    private fun parseJobs(e: JsonElement): List<VideoJob> = runCatching { e.jsonArray.mapNotNull { parseJob(it) } }.getOrDefault(emptyList())

    private fun parseRequests(e: JsonElement): List<VideoRequest> = runCatching {
        e.jsonArray.mapNotNull { v ->
            val o = v.jsonObject
            val clip = parseClip(o["clip"] ?: return@mapNotNull null) ?: return@mapNotNull null
            VideoRequest(o.str("rid"), o.str("file"), clip, o.str("when").ifBlank { "now" }, o.str("by"), o.long("at"))
        }
    }.getOrDefault(emptyList())
}
