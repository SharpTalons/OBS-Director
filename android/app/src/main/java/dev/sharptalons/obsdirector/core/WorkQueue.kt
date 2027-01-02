package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.ui.failure
import kotlinx.serialization.Serializable
import kotlin.math.roundToLong

/*
 * The Queue page's words and order, worked out from snapshots of what the app already knows. No work is done or kept
 * here: [Work] takes the snapshots, and this turns them into the lines of the page. Kept apart so it can be tested.
 */

enum class WorkKind(val words: String) {
    EXTRACT("Extracting video"), PHONE_COPY("Making a copy for a phone"), PIECE("Extracting a missing part"),
    SEND("Sending video to this phone"), SYNC("Syncing OBS sound"), SAVE("Saving OBS sound"), LINE_UP("Lining up OBS sound"),
    WAVEFORM("Drawing waveforms"), CAPTIONS("Generating captions"), TRANSLATE("Translating captions"),
    DOWNLOAD("Captions download"), SHARE("Preparing a file"),
    EXPORT("Exporting a video"), CHECK("Checking the clip list"), LIST("Sending the clip list"),
}

enum class WorkState { NEEDS_YOU, WORKING, WAITING, STOPPED, DONE }

enum class WorkKey(val words: String) {
    TRY_AGAIN("Try again"), FREE_SPACE("Free up space"), CONNECT("Connect"), GENERATE_NOW("Generate now"), TRANSLATE_NOW("Translate now"),
    SETTINGS("Open settings"), DO_IT("Do it"),
}

/** What one thing holds several tasks back: said once. */
enum class Cause { STREAM, PC_AWAY, PC_CLOSED, PC_PAUSED, PC_SPACE, MONITORING, WIFI, ROOM, MODEL, POWER, EXPORT, BATTERY, MEMORY }

/** A failure that may well not happen again once its cause has ended: tried again by itself, once. */
enum class Passing { LINK, INTERNET, WIFI, AGAIN }

data class Step(val words: String, val done: Boolean = false, val current: Boolean = false, val percent: Int? = null)

data class Task(
    val id: String,
    val kind: WorkKind,
    val name: String,
    val session: String = "",
    val state: WorkState,
    val percent: Int? = null,
    val why: String = "",
    val action: WorkKey? = null,
    val startedAt: Long = 0,
    /** the clip it is for (to open it), its OBS file or entry, and the PC job */
    val clipId: String = "",
    val file: String = "",
    val job: String = "",
    /** when its session began, for the day's colour */
    val at: Long = 0,
    val cause: Cause? = null,
    val passing: Passing? = null,
    val cancel: Boolean = false,
    val first: Boolean = false,
    /** the PC is away: what it said last */
    val dim: Boolean = false,
    /** how much room it needs on this phone */
    val bytes: Long = 0,
    /** how much work it is: seconds of clip, or bytes ([byBytes]) */
    val units: Double = 0.0,
    /** seconds left, only from speed measured on this phone or PC */
    val left: Long? = null,
    val steps: List<Step> = emptyList(),
    /** when this failure or stop happened, where that is known */
    val stamp: Long = 0,
    /** what it is doing, where the kind's own words say too little: "Translating to French" */
    val doing: String = "",
) {
    val words: String get() = doing.ifEmpty { kind.words }
}

/** "Generate now" and "Translate now": the same thing asked of two kinds of work. */
val WorkKey.isNow: Boolean get() = this == WorkKey.GENERATE_NOW || this == WorkKey.TRANSLATE_NOW

/** A clip's second language as this phone has it. [pending]: some of it is still to be translated. */
data class Translation(
    val clipId: String, val lang: String, val name: String, val pending: Boolean,
    val stopped: Boolean = false, val working: Boolean = false, val percent: Int? = null,
    /** the translator gave up */
    val failed: String? = null,
    /** what holds it back, in the captions' words; null: nothing */
    val hold: String? = null, val canForce: Boolean = false,
    /** what it needs and hasn't got */
    val missing: List<CaptionModel.State> = emptyList(),
    val cantRun: Boolean = false,
)

/** A clip as this phone knows it. */
data class ClipFact(val name: String, val session: String, val at: Long, val file: String, val seconds: Double, val startMs: Long = 0,
                    /** its session's entry, as lining up knows it */
                    val entry: String = "")

data class SendFailure(val words: String, val passing: Boolean, val retry: Boolean, val job: String, val quality: String, val title: String,
                       val lengthMs: Long, val replaces: String = "",
                       /** when it failed: the same words later are another failure */
                       val at: Long = 0)

data class Download(val key: String, val name: String, val state: CaptionModel.State, val bytes: Long, val language: Boolean = false)

/** Everything the page is made from, at one moment. */
data class WorkInput(
    val now: Long = 0,
    val connected: Boolean = true,
    val jobs: List<VideoJob> = emptyList(),
    /** while the PC is away, the time its jobs were last heard: "10:42" */
    val asOf: String = "",
    val app: PcApp? = null,
    val coming: Map<String, PhoneVideos.Coming> = emptyMap(),
    val wanted: Map<String, PhoneVideos.Wanted> = emptyMap(),
    val noRoom: Map<String, Long> = emptyMap(),
    val sendFailed: Map<String, SendFailure> = emptyMap(),
    /** "obs file|clip id" -> when its video was saved here */
    val saved: Map<String, Long> = emptyMap(),
    val syncs: Map<String, ObsRecordingSync> = emptyMap(),
    val syncPaused: String? = null,
    val aac: Map<String, Director.AacJob> = emptyMap(),
    val aacFailed: Map<String, String> = emptyMap(),
    val aacHere: Set<String> = emptySet(),
    val hiddenObs: Set<String> = emptySet(),
    val recording: String? = null,
    val swaps: Map<String, SessionSwap.State> = emptyMap(),
    val drawing: Waveforms.Progress? = null,
    val drawWaits: String? = null,
    val captions: Map<String, CaptionState> = emptyMap(),
    val captionOrder: List<String> = emptyList(),
    val captionStopped: Set<String> = emptySet(),
    val noSpeechAt: Map<String, Long> = emptyMap(),
    val downloads: List<Download> = emptyList(),
    val translations: List<Translation> = emptyList(),
    /** clips whose captions were generated lately */
    val captioned: Set<String> = emptySet(),
    val busy: Set<String> = emptySet(),
    /** videos being made to share, and those waiting their turn */
    val shares: List<ShareMake.Job> = emptyList(),
    val exporting: Boolean = false,
    val checking: Boolean = false,
    val sending: Set<String> = emptySet(),
    val failedLists: Map<String, String> = emptyMap(),
    val clips: Map<String, ClipFact> = emptyMap(),
    /** OBS file or entry -> its session's name and start */
    val sessions: Map<String, Pair<String, Long>> = emptyMap(),
    val deleted: Set<String> = emptySet(),
    val monitoring: Boolean = false,
    /** ids already tried again by themselves */
    val tried: Set<String> = emptySet(),
)

const val TRIED = "Tried again by itself"

object WorkQueue {
    private val PASSING_ERRORS = setOf("timeout", "disconnected", "not_connected")
    /** words of a failed video job that asking again would only repeat */
    private val NO_AGAIN = setOf("nothing_captured", "recording_missing", "no_sound")
    private const val DAY_MS = 24 * 60 * 60_000L

    // ------------------------------------------------------------- from each source

    fun tasks(i: WorkInput): List<Task> = once(i, chain(videos(i) + sends(i) + syncs(i) + saves(i) + lineUps(i) + waveforms(i) +
        captions(i) + translations(i) + downloads(i) + others(i), i.clips, i.captioned))

    private fun fact(i: WorkInput, clipId: String) = i.clips[clipId]
    private fun session(i: WorkInput, file: String) = i.sessions[file] ?: (named(i, file).first to 0L)

    /** an OBS file or entry named only by when it began: "2026-12-13 10-00-00", "session-20261213-100000" */
    private val STAMP = Regex("(session-)?(\\d{4})-?(\\d{2})-?(\\d{2})[ _T-]?(\\d{2})-?(\\d{2})-?(\\d{2})")

    /** A session's row: its name and, under it, when it was; with no name of its own, when it was and nothing under it. */
    private fun named(i: WorkInput, file: String): Pair<String, String> {
        val base = file.substringBeforeLast('.')
        val known = i.sessions[file]?.first
        val stamp = STAMP.matchEntire(base) ?: return base to known.orEmpty()
        if (known != null) return known to ""
        val n = stamp.groupValues.drop(2).map { it.toInt() }
        val at = java.util.GregorianCalendar(n[0], n[1] - 1, n[2], n[3], n[4], n[5]).time
        return java.text.SimpleDateFormat("EEEE d MMMM · HH:mm", java.util.Locale.getDefault()).format(at) to ""
    }

    private fun videos(i: WorkInput): List<Task> {
        // only the newest job of a clip speaks for it
        val latest = i.jobs.groupBy { Triple(it.file, it.clipId, it.kind + it.height) }.map { (_, j) -> j.maxBy { it.created } }
        val order = VideoQueue.inOrder(i.jobs).map { it.id }
        val place = order.withIndex().associate { it.value to it.index }
        return (latest + i.jobs.filter { VideoQueue.active(it) }).distinctBy { it.id }.mapNotNull { j ->
            if (j.clipId in i.deleted) return@mapNotNull null
            val f = fact(i, j.clipId)
            val (session, at) = session(i, j.file)
            val kind = when (j.kind) { "phone" -> WorkKind.PHONE_COPY; "piece" -> WorkKind.PIECE; else -> WorkKind.EXTRACT }
            val t = Task("job:${j.id}", kind, f?.name ?: videoName(j, 0), session, WorkState.WAITING, clipId = j.clipId, file = j.file, job = j.id, at = at,
                units = f?.seconds ?: 0.0, startedAt = j.created, stamp = j.doneAt)
            val recent = (if (j.doneAt > 0) j.doneAt else j.created).let { it <= 0 || i.now - ms(it) < DAY_MS }
            val away = !i.connected
            when {
                VideoQueue.active(j) && away -> t.copy(cause = Cause.PC_AWAY, dim = true, why = "As of ${i.asOf}", startedAt = (place[j.id] ?: 0).toLong())
                VideoQueue.running(j) -> t.copy(state = WorkState.WORKING, percent = (j.progress.coerceIn(0.0, 1.0) * 100).toInt(),
                    why = if (j.state == "checking") "Checking the video" else "")
                VideoQueue.active(j) -> {
                    val cause = when {
                        j.state == "paused" -> null
                        i.app?.running == false -> Cause.PC_CLOSED
                        i.app?.waitsForStream == true -> Cause.STREAM
                        i.app?.paused == true -> Cause.PC_PAUSED
                        VideoQueue.noSpace(j) -> Cause.PC_SPACE
                        else -> null
                    }
                    val why = if (cause == Cause.PC_CLOSED) "The PC app isn't running." else VideoQueue.words(j, i.jobs, i.app)
                    t.copy(cause = cause, why = why, startedAt = (place[j.id] ?: 0).toLong())
                }
                j.state == "failed" || j.state == "missing" -> {
                    val gone = j.state == "missing" && j.reason == "video"
                    val words = if (gone) "The video was deleted or moved on the PC."
                        else failure(j.error, j.errorCode, j.state == "missing", f?.startMs ?: 0).line
                    // asking again needs the clip here, and must be able to end otherwise
                    val again = !away && f != null && j.kind.isEmpty() && (gone || j.errorCode !in NO_AGAIN && j.state != "missing")
                    t.copy(state = WorkState.NEEDS_YOU, why = words, action = WorkKey.TRY_AGAIN.takeIf { again }, dim = away)
                }
                j.state == "cancelled" && recent && j.kind.isEmpty() ->
                    t.copy(state = WorkState.STOPPED, why = "Cancelled on the PC", action = WorkKey.DO_IT.takeIf { !away && f != null })
                else -> null
            }
        }
    }

    private fun sends(i: WorkInput): List<Task> = (i.coming.keys + i.wanted.keys + i.noRoom.keys + i.sendFailed.keys).distinct().mapNotNull { key ->
        val file = key.substringBeforeLast('|')
        val clipId = key.substringAfterLast('|')
        if (clipId in i.deleted) return@mapNotNull null
        val f = fact(i, clipId)
        val (session, at) = session(i, file)
        val wish = i.wanted[key]
        val came = i.coming[key]
        val failed = i.sendFailed[key]
        val job = i.jobs.filter { it.file == file && it.clipId == clipId && it.kind.isEmpty() }.maxByOrNull { it.created }
        val size = wish?.asked ?: failed?.quality ?: "720"
        val bytes = job?.video?.let { VideoSizes.bytes(it, wish?.lengthMs ?: failed?.lengthMs ?: 0, VideoSizes.effective(size, it)) } ?: 0L
        val t = Task("send:$key", WorkKind.SEND, f?.name ?: wish?.title?.ifBlank { null } ?: failed?.title ?: "A clip", session, WorkState.WAITING,
            clipId = clipId, file = file, job = job?.id.orEmpty(), at = at, units = bytes.toDouble(), stamp = failed?.at ?: 0)
        when {
            came != null -> t.copy(state = WorkState.WORKING, percent = came.fraction?.let { (it.coerceIn(0f, 1f) * 100).toInt() },
                why = if (came.fraction == null) came.words else comingWords(came.words), cancel = true)
            key in i.noRoom -> t.copy(state = WorkState.NEEDS_YOU, cause = Cause.ROOM, action = WorkKey.TRY_AGAIN, bytes = i.noRoom.getValue(key),
                why = "Not enough room on this phone · needs " + dev.sharptalons.obsdirector.ui.mbText(i.noRoom.getValue(key)), cancel = wish != null)
            failed != null -> t.copy(state = WorkState.NEEDS_YOU, why = failed.words, action = WorkKey.TRY_AGAIN.takeIf { failed.retry && job?.done == true },
                passing = Passing.LINK.takeIf { failed.passing && failed.retry && job?.done == true })
            wish == null -> null
            !i.connected -> t.copy(cause = Cause.PC_AWAY, why = "Comes when the PC is connected", cancel = true)
            job?.done != true -> t.copy(why = "Comes by itself once the video is extracted", cancel = true)
            else -> t.copy(why = "Comes by itself", cancel = true)
        }
    }

    /** What a video on its way says besides how far it is: "" when that is nothing the row's title doesn't say. */
    private fun comingWords(words: String): String {
        val rest = words.replace(Regex("[ ·]*\\d+%"), "").trim()
        return when (rest) { "Coming to the phone", "Downloading" -> ""; "Phone copy" -> "The PC is making a phone copy"; else -> rest }
    }

    private fun syncs(i: WorkInput): List<Task> = i.syncs.values.mapNotNull { s ->
        val (name, under) = named(i, s.file)
        val at = session(i, s.file).second
        val left = (s.bytesTotal - s.bytesDone).coerceAtLeast(0)
        val t = Task("sync:${s.file}", WorkKind.SYNC, name, under, WorkState.WAITING, file = s.file, at = at,
            units = left.toDouble(), cancel = true, stamp = s.updatedAt)
        if (s.file in i.aac) return@mapNotNull null
        when (s.state) {
            Sync.WANTED, Sync.WAITING_PC, Sync.FETCHING, Sync.VERIFYING -> when {
                s.state == Sync.VERIFYING -> t.copy(state = WorkState.WORKING, why = "Checking the copy…")
                s.file == i.recording -> t.copy(why = "Saves here when the recording stops")
                !i.connected -> t.copy(cause = Cause.PC_AWAY, why = "Saves when the PC is back")
                s.state == Sync.WAITING_PC || s.token.isEmpty() -> t.copy(why = "Waiting for the PC")
                i.syncPaused == "listening" -> t.copy(cause = Cause.MONITORING, why = "Paused while you listen")
                i.syncPaused == "dropout" -> t.copy(why = "Paused for the live sound")
                s.state == Sync.FETCHING -> t.copy(state = WorkState.WORKING,
                    percent = if (s.bytesTotal > 0) (s.bytesDone * 100 / s.bytesTotal).toInt().coerceIn(0, 100) else 0)
                else -> t.copy(why = "Next")
            }
            Sync.FAILED -> t.copy(state = WorkState.NEEDS_YOU, cancel = false, action = WorkKey.TRY_AGAIN, why = "Couldn't get OBS's sound",
                passing = Passing.LINK.takeIf { s.error in PASSING_ERRORS })
            Sync.GONE -> t.copy(state = WorkState.STOPPED, cancel = false, why = "The PC no longer has its sound", action = WorkKey.DO_IT)
            else -> null
        }
    }

    private fun saves(i: WorkInput): List<Task> = (i.aac.keys + i.aacFailed.keys).distinct().map { file ->
        val (name, under) = named(i, file)
        val at = session(i, file).second
        val job = i.aac[file]
        val t = Task("aac:$file", WorkKind.SAVE, name, under, WorkState.WORKING, file = file, at = at)
        if (job != null) t.copy(percent = if (job.stage == "converting") job.percent / 5 else 20 + job.percent * 4 / 5, cancel = true)
        else {
            val error = i.aacFailed.getValue(file)
            val (words, again) = when (error) {
                "no_audio" -> "That recording has no sound to save." to false
                "recording_missing" -> "That recording isn't on the PC any more." to false
                "unknown_recording" -> "The PC can't find that recording." to false
                "still_recording" -> "OBS is still making that recording. Save it once it stops." to true
                in PASSING_ERRORS -> "Not connected to the PC." to true
                else -> "The PC couldn't make the AAC file." to true
            }
            t.copy(state = WorkState.NEEDS_YOU, why = words, action = WorkKey.TRY_AGAIN.takeIf { again }, passing = Passing.LINK.takeIf { error in PASSING_ERRORS })
        }
    }

    private fun lineUps(i: WorkInput): List<Task> = i.swaps.map { (entry, s) ->
        val (name, under) = named(i, entry)
        val at = session(i, entry).second
        val t = Task("swap:$entry", WorkKind.LINE_UP, name, under, WorkState.WAITING, file = entry, at = at)
        when (s) {
            SessionSwap.State.AfterSession -> t.copy(why = "OBS's sound goes in when this session ends")
            is SessionSwap.State.Working -> t.copy(state = WorkState.WORKING, percent = s.percent)
            is SessionSwap.State.NoRoom -> t.copy(state = WorkState.NEEDS_YOU, cause = Cause.ROOM, action = WorkKey.TRY_AGAIN, bytes = s.needMb * 1_048_576,
                why = "Not enough room: free ${s.needMb} MB")
            is SessionSwap.State.Failed -> t.copy(state = WorkState.NEEDS_YOU, action = WorkKey.TRY_AGAIN, why = s.why)
        }
    }

    private fun waveforms(i: WorkInput): List<Task> {
        val t = Task("waves", WorkKind.WAVEFORM, "Waveforms", "", WorkState.WORKING)
        i.drawing?.let { p -> return listOf(t.copy(percent = if (p.total > 0) p.done * 100 / p.total else null, why = "${p.done} of ${p.total} sessions drawn")) }
        val why = i.drawWaits ?: return emptyList()
        return listOf(t.copy(state = WorkState.WAITING, why = why, cause = Cause.MONITORING.takeIf { i.monitoring }))
    }

    private fun captions(i: WorkInput): List<Task> {
        val place = i.captionOrder.withIndex().associate { it.value to it.index }
        val stopped = i.captionStopped.filter { i.captions[it] == CaptionState.Off }
        return i.captions.entries.mapNotNull { (id, s) ->
            val f = fact(i, id) ?: return@mapNotNull null
            val t = Task("cap:$id", WorkKind.CAPTIONS, f.name, f.session, WorkState.WAITING, clipId = id, file = f.file, at = f.at, units = f.seconds,
                startedAt = (place[id] ?: Int.MAX_VALUE).toLong())
            when (s) {
                is CaptionState.Making -> t.copy(state = WorkState.WORKING, percent = s.percent, cancel = true)
                is CaptionState.Waiting -> captionWait(t, s)
                is CaptionState.NoModel -> {
                    val wifi = s.why == "Not on Wi-Fi"
                    t.copy(cancel = true, cause = if (wifi) Cause.WIFI else Cause.MODEL,
                        state = if (s.percent != null || wifi) WorkState.WAITING else WorkState.NEEDS_YOU,
                        why = when { s.percent != null -> "Waiting for the download"; wifi -> "Waiting for Wi-Fi"; else -> s.why ?: "The captions download isn't here" },
                        action = WorkKey.SETTINGS.takeIf { s.percent == null })
                }
                is CaptionState.Failed -> t.copy(state = WorkState.NEEDS_YOU, why = s.why, action = WorkKey.TRY_AGAIN.takeIf { s.why != CaptionNative.CANT_RUN })
                CaptionState.NoSpeech -> t.copy(state = WorkState.STOPPED, why = "No speech found", action = WorkKey.DO_IT, stamp = i.noSpeechAt[id] ?: 0)
                    .takeIf { i.now - (i.noSpeechAt[id] ?: 0) < DAY_MS }
                CaptionState.Off -> t.copy(state = WorkState.STOPPED, why = "Captions cancelled", action = WorkKey.DO_IT).takeIf { id in stopped }
                is CaptionState.Ready -> null
            }
        }
    }

    private fun translations(i: WorkInput): List<Task> = i.translations.mapNotNull { tr ->
        val f = fact(i, tr.clipId) ?: return@mapNotNull null
        val t = Task("tr:${tr.clipId}|${tr.lang}", WorkKind.TRANSLATE, f.name, f.session, WorkState.WAITING, clipId = tr.clipId, file = f.file, at = f.at,
            units = f.seconds, startedAt = Int.MAX_VALUE.toLong(), doing = "Translating to ${tr.name}")
        val before = i.captions[tr.clipId]
        val failedDownload = tr.missing.firstOrNull { !it.mobile && it.why != null }
        val failure = tr.failed?.takeIf { it != Translator.NO_MEMORY }
        when {
            // cancelled: kept under Skipped or stopped, also while the captions it follows are still to come
            tr.stopped && (tr.pending || before is CaptionState.Making || before is CaptionState.Waiting) ->
                t.copy(state = WorkState.STOPPED, why = "Translation cancelled", action = WorkKey.DO_IT)
            // the captions come first: it follows them
            before is CaptionState.Making || before is CaptionState.Waiting -> t.copy(why = "Starts when the captions are generated", cancel = true)
            !tr.pending -> null
            tr.cantRun -> t.copy(state = WorkState.NEEDS_YOU, why = TranslateNative.CANT_RUN)
            tr.working -> t.copy(state = WorkState.WORKING, percent = tr.percent, cancel = true)
            failedDownload != null -> t.copy(state = WorkState.NEEDS_YOU, why = failedDownload.why!!, action = WorkKey.TRY_AGAIN)
            tr.missing.any { it.percent != null } -> t.copy(why = "Waiting for the download", cancel = true)
            failure != null -> t.copy(state = WorkState.NEEDS_YOU, why = failure, action = WorkKey.TRY_AGAIN,
                passing = Passing.AGAIN.takeIf { failure == Translator.STOPPED_WORKING })
            tr.missing.any { it.mobile } -> t.copy(why = "Waiting for Wi-Fi", cancel = true)
            tr.missing.isNotEmpty() -> t.copy(state = WorkState.NEEDS_YOU, why = "${tr.name} isn't on this phone", action = WorkKey.TRY_AGAIN)
            else -> {
                val why = tr.hold ?: tr.failed ?: "Next"
                val waits = captionWait(t, CaptionState.Waiting(why, tr.canForce || tr.failed != null, true))
                waits.copy(action = WorkKey.TRANSLATE_NOW.takeIf { waits.action != null })
            }
        }
    }

    private fun captionWait(t: Task, s: CaptionState.Waiting): Task {
        val why = s.why
        val cause = when {
            why == "Waiting until you stop monitoring" -> Cause.MONITORING
            why == "Waiting for the export to finish" -> Cause.EXPORT
            why == "Waiting: power saving is on" -> Cause.POWER
            why.startsWith("Waiting: battery") -> Cause.BATTERY
            why.startsWith("Waiting for free memory") -> Cause.MEMORY
            else -> null
        }
        val needs = cause == Cause.MEMORY || why.startsWith("Its audio")
        val behind = why.startsWith("Next,") || why.endsWith(" to finish") && "export" !in why
        return t.copy(state = if (needs) WorkState.NEEDS_YOU else WorkState.WAITING, why = why, cause = cause, cancel = true, first = behind,
            action = WorkKey.GENERATE_NOW.takeIf { s.canForce })
    }

    private fun downloads(i: WorkInput): List<Task> = i.downloads.mapNotNull { d ->
        val s = d.state
        val t = Task("dl:${d.key}", WorkKind.DOWNLOAD, d.name, "", WorkState.WORKING, units = d.bytes.toDouble(), doing = if (d.language) "Language download" else "")
        when {
            s.percent != null -> t.copy(percent = s.percent, cancel = true)
            // (a language's download has no settings to open: it can be given up)
            s.mobile && d.language -> t.copy(state = WorkState.WAITING, why = "Waiting for Wi-Fi", cancel = true, passing = Passing.WIFI)
            s.mobile -> t.copy(state = WorkState.WAITING, why = "Waiting for Wi-Fi", cause = Cause.WIFI, action = WorkKey.SETTINGS, passing = Passing.WIFI)
            s.why != null -> t.copy(state = WorkState.NEEDS_YOU, why = s.why, action = if (s.why == CaptionNative.CANT_RUN) null else WorkKey.TRY_AGAIN,
                passing = Passing.INTERNET.takeIf { !s.damaged && (s.why == "No internet" || s.why == "The connection was lost") })
            else -> null
        }
    }

    private fun others(i: WorkInput): List<Task> = buildList {
        for (key in i.busy) add(Task("busy:$key", WorkKind.SHARE, if (key == "logsave") "Saving the log" else "Making a file to share", state = WorkState.WORKING))
        for (j in i.shares) add(Task("share:${j.id}", WorkKind.SHARE, "${j.spec.title}, to share", state = if (j.working) WorkState.WORKING else WorkState.WAITING,
            percent = j.percent.takeIf { j.working }, left = j.left(i.now), cancel = true, clipId = j.spec.clipId, file = j.spec.file,
            doing = if (j.spec.save) "Making a video to save" else "Making a video to share"))
        if (i.exporting) add(Task("export", WorkKind.EXPORT, "Exporting a video", state = WorkState.WORKING))
        if (i.checking) add(Task("check", WorkKind.CHECK, "Getting your recordings back", state = WorkState.WORKING))
        for (file in i.sending) add(Task("list:$file", WorkKind.LIST, named(i, file).first, named(i, file).second, WorkState.WORKING, file = file, at = session(i, file).second))
        for ((file, words) in i.failedLists) if (file !in i.sending)
            add(Task("list:$file", WorkKind.LIST, named(i, file).first, named(i, file).second, WorkState.NEEDS_YOU, why = words,
                action = WorkKey.TRY_AGAIN, file = file, at = session(i, file).second))
    }

    /** job times come in seconds from some PCs, milliseconds from others */
    private fun ms(t: Long) = if (t in 1..99_999_999_999L) t * 1000 else t

    // ------------------------------------------------------------- tried again by itself

    /** A passing failure not yet tried again waits for its cause to end; one tried says so. */
    private fun once(i: WorkInput, tasks: List<Task>): List<Task> = tasks.map { t ->
        when {
            t.state == WorkState.NEEDS_YOU && t.passing != null && t.passing != Passing.AGAIN && t.id !in i.tried -> t.copy(state = WorkState.WAITING, action = null,
                cause = if (t.passing == Passing.LINK && !i.connected) Cause.PC_AWAY else t.cause,
                why = t.why.trimEnd('.') + ". Tries again by itself when " + when (t.passing) {
                    Passing.LINK -> "the PC is connected."; Passing.INTERNET -> "the internet is back."; Passing.WIFI -> "there is Wi-Fi."
                    Passing.AGAIN -> ""
                })
            t.id in i.tried -> t.copy(why = if (t.why.isEmpty()) TRIED else "$TRIED · ${t.why}")
            else -> t
        }
    }

    /** The failures to try again now: their cause has ended, and they weren't tried before. */
    fun retries(raw: List<Task>, tried: Set<String>, connected: Boolean, online: Boolean, unmetered: Boolean): List<Task> = raw.filter { t ->
        t.id !in tried && when (t.passing) { Passing.LINK -> connected; Passing.INTERNET -> online; Passing.WIFI -> unmetered; Passing.AGAIN -> true; null -> false }
    }

    /** As [tasks], with the passing failures still as they are, for [retries]. */
    fun failures(i: WorkInput): List<Task> = (sends(i) + syncs(i) + saves(i) + downloads(i) + translations(i)).filter { it.passing != null }

    // ------------------------------------------------------------- one row for one clip

    private fun stepWords(k: WorkKind) = when (k) {
        WorkKind.EXTRACT -> "Extracting"; WorkKind.PHONE_COPY -> "Phone copy"; WorkKind.SEND -> "Sending"; WorkKind.LINE_UP -> "Lining up"
        WorkKind.WAVEFORM -> "Waveform"; WorkKind.CAPTIONS -> "Captions"; else -> k.words
    }
    /** A video still waiting in the PC's own list. */
    fun queuedOnPc(t: Task) = t.state == WorkState.WAITING && t.job.isNotEmpty() &&
        (t.kind == WorkKind.EXTRACT || t.kind == WorkKind.PHONE_COPY || t.kind == WorkKind.PIECE)

    private val ORDER = listOf(WorkKind.EXTRACT, WorkKind.PHONE_COPY, WorkKind.SEND, WorkKind.LINE_UP, WorkKind.WAVEFORM, WorkKind.CAPTIONS, WorkKind.TRANSLATE)

    /** The steps of one clip that follow one another become one row. */
    private fun chain(tasks: List<Task>, clips: Map<String, ClipFact>, captioned: Set<String>): List<Task> {
        val live = tasks.filter { it.clipId.isNotEmpty() && it.kind in ORDER && it.state != WorkState.STOPPED }.groupBy { it.clipId }
        val taken = HashSet<String>()
        val rows = live.mapNotNull { (_, all0) ->
            val busy = all0.any { it.state == WorkState.WORKING || it.state == WorkState.NEEDS_YOU }
            val its = all0.filterNot { busy && queuedOnPc(it) }
            // a session's lining up joins a clip's row only when that row is the session's only one
            if (its.isEmpty()) return@mapNotNull null
            fun entry(v: List<Task>) = clips[v.first().clipId]?.entry.orEmpty()
            val mine = entry(its)
            val lining = tasks.filter { t -> t.kind == WorkKind.LINE_UP && t.file == mine && live.values.count { v -> entry(v) == mine } == 1 }
            val all = (its + lining).sortedBy { ORDER.indexOf(it.kind) }
            // being sent: it has been extracted
            val extracted = all.any { it.kind == WorkKind.SEND && it.job.isNotEmpty() } && all.none { it.kind == WorkKind.EXTRACT }
            // being translated: its captions have just been generated
            val translating = all.any { it.kind == WorkKind.TRANSLATE }
            val generated = translating && all.none { it.kind == WorkKind.CAPTIONS } && its.first().clipId in captioned
            if (all.size + (if (extracted) 1 else 0) + (if (generated) 1 else 0) < 2) return@mapNotNull null
            val now = all.firstOrNull { it.state == WorkState.NEEDS_YOU } ?: all.firstOrNull { it.state == WorkState.WORKING } ?: all.first()
            taken += all.map { it.id }
            // with a translation to follow, the steps are said in full: "Generating captions → Translating to French"
            fun words(t: Task) = if (translating && t.kind == WorkKind.CAPTIONS) t.kind.words else t.doing.takeIf { t.kind == WorkKind.TRANSLATE } ?: stepWords(t.kind)
            val earlier = listOfNotNull(Step(stepWords(WorkKind.EXTRACT), done = true).takeIf { extracted },
                Step(WorkKind.CAPTIONS.words, done = true).takeIf { generated })
            // (done steps stand where they happened)
            val steps = (earlier + all.map { Step(words(it), current = it.id == now.id, percent = it.percent.takeIf { _ -> it.id == now.id }) })
            // the row keeps the current step's id, so its keys and its speed stay that step's
            now.copy(name = its.first().name, session = its.first().session, steps = steps)
        }
        return tasks.filter { it.id !in taken } + rows
    }

    // ------------------------------------------------------------- the page's order, cards and top line

    private fun lane(k: WorkKind) = when (k) {
        WorkKind.EXTRACT, WorkKind.PHONE_COPY, WorkKind.PIECE -> 0
        WorkKind.SEND -> 1
        WorkKind.SYNC, WorkKind.SAVE -> 2
        WorkKind.CAPTIONS, WorkKind.TRANSLATE -> 3
        else -> 4
    }

    /** A section's tasks, what comes next first: the PC's order for its videos, the captions' own queue. */
    fun section(tasks: List<Task>, state: WorkState): List<Task> = tasks.filter { it.state == state }
        // what is done is just newest first
        .sortedWith(compareBy<Task> { if (state == WorkState.DONE) 0 else lane(it.kind) }.thenBy { it.startedAt }.thenBy { it.id })

    /** A card of a section: one task, or [title] for several that wait for the same thing. */
    data class Card(val key: String, val tasks: List<Task>, val title: String = "", val act: WorkKey? = null)

    /** [room]: the phone's free bytes and what it keeps back. */
    fun fold(tasks: List<Task>, freeBytes: Long = 0, keptBytes: Long = 0): List<Card> {
        val shared = tasks.filter { it.cause != null }.groupBy { it.cause!! }.filterValues { it.size >= 2 }
        val done = HashSet<Cause>()
        return tasks.mapNotNull { t ->
            val its = t.cause?.let { shared[it] } ?: return@mapNotNull Card(t.id, listOf(t))
            if (!done.add(t.cause)) return@mapNotNull null
            val n = its.size
            val videos = its.all { lane(it.kind) <= 1 }
            val wait = "$n ${if (videos) "videos " else ""}wait"
            val force = its.firstNotNullOfOrNull { x -> x.action?.takeIf { it.isNow } }
            val (title, act) = when (t.cause) {
                Cause.STREAM -> "$wait: OBS is streaming" to null
                Cause.PC_AWAY -> "$wait: the PC isn't connected" to WorkKey.CONNECT
                Cause.PC_CLOSED -> "$wait: the PC app isn't running" to null
                Cause.PC_PAUSED -> "$wait: the PC app is paused" to null
                Cause.PC_SPACE -> "$wait: the PC is out of space" to null
                Cause.MONITORING -> "$wait: you are monitoring" to force
                Cause.WIFI -> "$wait for Wi-Fi" to WorkKey.SETTINGS
                Cause.ROOM -> {
                    val more = its.sumOf { it.bytes } + keptBytes - freeBytes
                    "$n need ${if (more > 0) dev.sharptalons.obsdirector.ui.mbText(more) + " " else ""}more room" to WorkKey.FREE_SPACE
                }
                Cause.MODEL -> "$wait: the captions download isn't here" to WorkKey.SETTINGS
                Cause.POWER -> "$wait: power saving is on" to force
                Cause.EXPORT -> "$wait: an export is running" to null
                Cause.BATTERY -> "$wait: the battery is low" to force
                Cause.MEMORY -> "$wait for free memory" to force
            }
            Card("cause:${t.state}:${t.cause}", its, title, act)
        }
    }

    /** In the PC's numbered list the number says the place: "In the queue · 3rd" (which counts the one being made) goes. */
    fun inList(why: String): String = if (why.matches(Regex("In the queue · (next|\\d+(st|nd|rd|th))"))) "" else why

    /**
     * What a row under its shared reason still has to say: not the reason again. [asOf]: the card says when the PC was
     * last heard.
     */
    fun underCause(t: Task, asOf: Boolean): String = when {
        t.cause == Cause.ROOM -> if (t.kind == WorkKind.SEND) "Needs " + dev.sharptalons.obsdirector.ui.mbText(t.bytes) else "Needs ${t.bytes / 1_048_576} MB more"
        t.dim -> if (asOf) "" else t.why
        t.passing != null -> t.why.substringBefore(" when the PC").substringBefore(" when there is") + "."
        t.why.startsWith(TRIED) -> TRIED
        // the download's own reason says more than that it isn't here
        t.cause == Cause.MODEL && t.why != "The captions download isn't here" && t.why != "Waiting for the download" -> t.why
        else -> ""
    }

    /** "2 working, 5 waiting. About 6 min left." */
    fun headline(tasks: List<Task>): String {
        val need = tasks.count { it.state == WorkState.NEEDS_YOU }
        val working = tasks.count { it.state == WorkState.WORKING }
        val waiting = tasks.count { it.state == WorkState.WAITING }
        if (need + working + waiting == 0) return "All done."
        val parts = ArrayList<String>()
        if (need > 0) parts += if (need == 1) "1 needs you." else "$need need you."
        val rest = listOfNotNull(if (working > 0) "$working working" else null, if (waiting > 0) "$waiting waiting" else null).joinToString(", ")
        if (rest.isNotEmpty()) parts += "$rest."
        total(tasks)?.let { (secs, all) -> parts += "${if (all) "About" else "At least"} ${minutes(secs)} left." }
        return parts.joinToString(" ")
    }

    /**
     * How long until all is done, from the tasks with a measured figure; null when none has one. True when every task to
     * come has one and nothing holds any back, else it is the least it can be.
     */
    private fun total(tasks: List<Task>): Pair<Long, Boolean>? {
        val to = tasks.filter { it.state == WorkState.WORKING || it.state == WorkState.WAITING }
        val known = to.filter { it.left != null }
        if (known.isEmpty()) return null
        val longest = known.groupBy { lane(it.kind) }.values.maxOf { l -> l.sumOf { it.left!! } }
        return longest.takeIf { it <= MOST_LEFT }?.let { it to (known.size == to.size && to.none { t -> t.cause != null || t.steps.size > 1 }) }
    }

    fun minutes(seconds: Long): String {
        val m = ((seconds + 59) / 60).coerceAtLeast(1)
        return if (m < 60) "$m min" else "${m / 60} h ${m % 60} min"
    }

    // ------------------------------------------------------------- time left, from real speed only

    private const val MOST_LEFT = 3 * 60 * 60L
    private const val KEPT_SPEEDS = 5

    /** Measured as bytes a second; else as seconds of work for a second of clip. */
    fun byBytes(k: WorkKind) = k == WorkKind.SEND || k == WorkKind.SYNC || k == WorkKind.DOWNLOAD

    /** One measurement more; [took] seconds for [units]. Too short to say anything is not kept. */
    fun measured(had: List<Double>, kind: WorkKind, units: Double, took: Double): List<Double> =
        if (units <= 0 || took < 2) had else (had + if (byBytes(kind)) units / took else took / units).takeLast(KEPT_SPEEDS)

    /** The middle one of the last five; null until two were measured. */
    fun speed(had: List<Double>): Double? {
        if (had.size < 2) return null
        val s = had.takeLast(KEPT_SPEEDS).sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    fun left(t: Task, speed: Double?): Long? {
        if (speed == null || speed <= 0 || t.units <= 0) return null
        if (t.state != WorkState.WORKING && t.state != WorkState.WAITING) return null
        // a sync's units are already what is still to come
        val done = if (t.kind == WorkKind.SYNC) 0.0 else (t.percent ?: 0) / 100.0
        val all = if (byBytes(t.kind)) t.units / speed else speed * t.units
        return (all * (1 - done)).roundToLong().takeIf { it in 1..MOST_LEFT }
    }

    // ------------------------------------------------------------- what is done, kept

    /** A line kept after its task has gone: done, stopped by the person, or failed. No words of captions in it. */
    @Serializable
    data class Past(val id: String, val kind: String, val name: String, val session: String = "", val why: String = "", val at: Long = 0,
                    val clipId: String = "", val file: String = "", val state: String = "DONE", val day: Long = 0,
                    /** when the failure it keeps happened, where that is known */
                    val stamp: Long = 0, val doing: String = "")

    const val MOST_PAST = 100

    /** [add] on top of [had]: one line a task, the newest first, a day's worth, at most a hundred. */
    fun keep(had: List<Past>, add: List<Past>, now: Long): List<Past> =
        (add + had).distinctBy { it.id }.filter { now - it.at < DAY_MS }.sortedByDescending { it.at }.take(MOST_PAST)

    fun past(t: Task, why: String, now: Long, state: WorkState = WorkState.DONE) =
        Past(t.id, t.kind.name, t.name, t.session, why, now, t.clipId, t.file, state.name, t.at, t.stamp, t.doing)

    fun task(p: Past): Task? = runCatching {
        Task(p.id, WorkKind.valueOf(p.kind), p.name, p.session, WorkState.valueOf(p.state), why = p.why, clipId = p.clipId, file = p.file, at = p.day, startedAt = -p.at,
            stamp = if (p.state == WorkState.STOPPED.name) p.at else p.stamp, doing = p.doing)
    }.getOrNull()

    /** What was finished, or switched off by the person, between [was] and [now]. */
    fun finished(was: WorkInput, now: WorkInput): List<Past> = buildList {
        val at = now.now
        fun done(t: Task, why: String) = add(past(t, why, at))
        val before = tasks(was).associateBy { it.id }
        // a chained clip's row stands for one step only, so each source is asked by itself
        val raw = (videos(was) + sends(was) + captions(was) + translations(was) + syncs(was) + saves(was) + lineUps(was) + downloads(was)).associateBy { it.id }
        for (j in now.jobs) if (j.done) raw["job:${j.id}"]?.let { t -> if (was.jobs.any { it.id == j.id && !it.done }) done(t, "Extracted") }
        for (key in was.coming.keys - now.coming.keys) {
            val saved = now.saved[key] ?: continue
            if (saved != was.saved[key]) raw["send:$key"]?.let { done(it, "Sent to this phone") }
        }
        for ((file, s) in now.syncs) if (s.state == Sync.SYNCED) raw["sync:$file"]?.let { done(it, "OBS's sound is on this phone") }
        for ((file, s) in was.syncs) {
            val gone = now.syncs[file]?.state ?: Sync.NONE
            if (gone == Sync.NONE && s.state != Sync.SYNCED && s.state != Sync.NONE && s.state != Sync.GONE && file !in now.hiddenObs)
                raw["sync:$file"]?.let { add(past(it, "You switched syncing off", at, WorkState.STOPPED)) }
        }
        for (file in was.aac.keys - now.aac.keys) if (file in now.aacHere) raw["aac:$file"]?.let { done(it, "Saved to this phone") }
        for ((id, s) in now.captions) if (s is CaptionState.Ready && was.captions[id] is CaptionState.Making) raw["cap:$id"]?.let { done(it, "Captions generated") }
        val waited = was.translations.filter { it.working }.map { it.clipId to it.lang }.toSet()
        for (tr in now.translations) if (!tr.pending && !tr.stopped && (tr.clipId to tr.lang) in waited)
            raw["tr:${tr.clipId}|${tr.lang}"]?.let { done(it, "Translated to ${tr.name}") }
        for ((entry, s) in was.swaps) if (s is SessionSwap.State.Working && entry !in now.swaps) raw["swap:$entry"]?.let { done(it, "OBS's sound is lined up") }
        for (d in now.downloads) if (d.state.ready && was.downloads.any { it.key == d.key && it.state.percent != null }) raw["dl:${d.key}"]?.let { done(it, "Downloaded") }
        val a = was.drawing; val b = now.drawing
        if (a != null && (b == null && now.drawWaits == null && a.done + 1 >= a.total)) before["waves"]?.let { done(it, "Drawn") }
    }
}
