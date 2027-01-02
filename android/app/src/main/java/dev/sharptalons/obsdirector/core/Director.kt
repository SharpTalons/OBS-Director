package dev.sharptalons.obsdirector.core

import kotlinx.serialization.json.put
import kotlinx.serialization.json.buildJsonObject
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Surface
import androidx.core.content.ContextCompat
import dev.sharptalons.obsdirector.audio.AudioEngine
import dev.sharptalons.obsdirector.audio.Loudness
import dev.sharptalons.obsdirector.audio.Levels
import dev.sharptalons.obsdirector.audio.SessionCapture
import dev.sharptalons.obsdirector.net.Connection
import dev.sharptalons.obsdirector.net.Protocol
import dev.sharptalons.obsdirector.net.data
import dev.sharptalons.obsdirector.net.ok
import dev.sharptalons.obsdirector.service.MonitorService
import dev.sharptalons.obsdirector.ui.FeedbackTokens
import dev.sharptalons.obsdirector.service.Notifier
import dev.sharptalons.obsdirector.video.VideoClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlinx.coroutines.withContext

/**
 * The app's single source of truth: the link to the plugin, what OBS is doing, the mix, clips,
 * alerts and desk messages. The UI observes it; the foreground service keeps it alive with the
 * screen off.
 */
@SuppressLint("StaticFieldLeak")
/** The clip that was running, as noted on disk in case the app went away. */
@kotlinx.serialization.Serializable
internal data class RunningClip(val session: String, val startMs: Long, val name: String, val number: Int)

/** Reads what an older version saved too: fields it no longer has are passed over. */
private val savedJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

internal fun runningClipFrom(text: String): RunningClip? = runCatching { savedJson.decodeFromString(RunningClip.serializer(), text) }.getOrNull()

/** how long a session waits for OBS to say which file it records, to know whether it goes on */
private const val NAME_ASK_MS = 3_000L

/** How long after the PC closed the connection before it counts as lost, while nothing was running. */
private const val CHANGE_OVER_MS = 12_000L

@android.annotation.SuppressLint("StaticFieldLeak") // holds only the application context
object Director {
    /** the message when a session with nothing in it goes */
    const val EMPTY_REMOVED = "Empty session removed\nIt had no sound and no clips."

    // the application context, which lives as long as the app: not a leak
    @android.annotation.SuppressLint("StaticFieldLeak")
    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // ---- link ----
    private val linkState = MutableStateFlow(LinkState.DISCONNECTED)
    val link: StateFlow<LinkState> get() = linkState
    private val pcState = MutableStateFlow<FoundPc?>(null)
    val pc: StateFlow<FoundPc?> get() = pcState
    private val linkError = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> get() = linkError
    /** Set while OBS is asking someone at the PC to press Allow for this phone. */
    private val approvalState = MutableStateFlow<String?>(null)
    val awaitingApproval: StateFlow<String?> get() = approvalState
    /** Set when the PC wants the booth's 4-digit PIN from this phone: what to tell the person (0.28) */
    private val pinAskState = MutableStateFlow<String?>(null)
    val pinAsk: StateFlow<String?> get() = pinAskState
    /** Counts the PC's "wrong PIN" answers, so the PIN box can shake and clear at each one */
    private val pinWrongState = MutableStateFlow(0)
    val pinWrong: StateFlow<Int> get() = pinWrongState
    private val lostSince = MutableStateFlow(0L)
    val lostAt: StateFlow<Long> get() = lostSince
    private val retries = MutableStateFlow(0)
    val retry: StateFlow<Int> get() = retries
    private val reconnectedGap = MutableStateFlow(0L)
    /** how long the last drop lasted, shown in the "Reconnected" banner for a few seconds */
    val reconnectedAfterMs: StateFlow<Long> get() = reconnectedGap
    private var connection: Connection? = null
    private var welcomed = false
    private val lookingState = MutableStateFlow(false)
    /** a PC this phone has been on isn't answering: it is tried quietly until it does, or the person cancels */
    val looking: StateFlow<Boolean> get() = lookingState
    /** the connection being made is to a known PC ([Settings.lastPcKnown]) */
    private var waitingFor = false
    /** looking was stopped because the app left the front: carried on when it comes back */
    private var putOff = false
    /** when OBS was lost, until it is back (the PC app may answer in between) */
    private var obsAwayAt = 0L
    private var pendingAlarm: kotlinx.coroutines.Job? = null
    private val finder by lazy { PcFinder(app, scope) }
    var pluginVersion = ""
        private set

    // ---- OBS ----
    private val statusState = MutableStateFlow(Status())
    val status: StateFlow<Status> get() = statusState
    /** False until OBS has said what it is doing on this connection, so nothing shows STOPPED by default. */
    private val statusSeenState = MutableStateFlow(false)
    val statusSeen: StateFlow<Boolean> get() = statusSeenState
    /** Set while this phone has asked OBS to stop and OBS hasn't yet: when (elapsed ms), 0 otherwise. */
    private val stoppingState = MutableStateFlow(0L)
    val stopping: StateFlow<Long> get() = stoppingState
    /** The last recording this connection saw stop: its length and file, until the next one starts. */
    data class StopReceipt(val lengthMs: Long, val file: String)
    private val lastStopState = MutableStateFlow<StopReceipt?>(null)
    val lastStop: StateFlow<StopReceipt?> get() = lastStopState

    // ---- audio ----
    private var engine: AudioEngine? = null
    /** This device may start, stop and pause the recording and end the stream: the PC allows one device at a time. */
    private val canControlState = MutableStateFlow(true)
    val canControl: StateFlow<Boolean> get() = canControlState
    /** This device is the PC's chosen controller, so its clip list is the one saved beside the recording. */
    /** OBS is closed on the PC and the OBS Director PC app is answering: clip lists and videos only */
    private val obsClosedState = MutableStateFlow(false)
    val obsClosed: StateFlow<Boolean> get() = obsClosedState
    private val canSendClipListState = MutableStateFlow(false)
    val canSendClipList: StateFlow<Boolean> get() = canSendClipListState
    private val canSendListsState = MutableStateFlow(false)
    /** a listener the booth lets send its own clip list (it shows on the PC under its name) */
    val canSendLists: StateFlow<Boolean> get() = canSendListsState
    private val hasControllerState = MutableStateFlow(false)
    /** the PC has chosen a controller (nobody sends lists until it has) */
    val hasController: StateFlow<Boolean> get() = hasControllerState
    private val usersState = MutableStateFlow(false)
    /** the plugin knows users and rights (0.23 on): listeners' lists, video to the phone */
    val users: StateFlow<Boolean> get() = usersState

    /** While a rescue is under way, or the PC's lists are still to be looked at: this phone's list isn't sent. */
    internal fun listsHeld() = ClipStore.rescue.value.let { it.needed || it.askPc }

    /** When each recording's clip list last went to the PC, and with how many clips. */
    @kotlinx.serialization.Serializable
    data class SentList(val at: Long, val clips: Int, val ids: List<String> = emptyList(),
                        /** each clip as it was sent ([ClipLists.signature]); empty in a note made before this was kept */
                        val sigs: Map<String, String> = emptyMap())
    private val sentState = MutableStateFlow<Map<String, SentList>>(emptyMap())
    val sentLists: StateFlow<Map<String, SentList>> get() = sentState

    private fun loadSent() {
        val kept = File(app.filesDir, "sent-lists.json")
        if (kept.exists() && runCatching { savedJson.decodeFromString<Map<String, SentList>>(kept.readText()) }.isFailure) SafeWrite.setAside(kept)
        sentState.value = runCatching {
            savedJson.decodeFromString<Map<String, SentList>>(File(app.filesDir, "sent-lists.json").readText())
        }.getOrDefault(emptyMap())
        }

    private fun markSent(file: String, clips: List<Clip>) {
        val m = (sentState.value + (file to SentList(System.currentTimeMillis(), clips.size, clips.map { it.id }, ClipLists.signatures(clips)))).entries
            .sortedByDescending { it.value.at }.take(200).associate { it.key to it.value }
        sentState.value = m
        val to = File(app.filesDir, "sent-lists.json")
        val text = kotlinx.serialization.json.Json.encodeToString(m)
        SafeWrite.later(to.path) { SafeWrite.text(to, text) }
    }

    /** Recording [file]'s clips moved by lining up alone ([Moved]): a list sent with the old times is still up to date. */
    internal fun movedSent(file: String, was: List<Clip>, now: List<Clip>) {
        val old = ClipLists.signatures(was)
        val moves = ClipLists.signatures(now).mapNotNull { (id, sig) ->
            val before = old[id]
            if (before == null || before == sig || !ClipLists.nearly(before, sig)) null else id to (before to sig)
        }.toMap()
        if (moves.isEmpty()) return
        fun on(sigs: Map<String, String>) = sigs.mapValues { (id, sig) -> moves[id]?.takeIf { it.first == sig }?.second ?: sig }
        sentClipLists[file]?.let { sentClipLists[file] = on(it) }
        tooLarge[file]?.let { tooLarge[file] = on(it) }
        val sent = sentState.value[file] ?: return
        val next = sentState.value + (file to sent.copy(sigs = on(sent.sigs)))
        sentState.value = next
        val to = File(app.filesDir, "sent-lists.json")
        val text = kotlinx.serialization.json.Json.encodeToString(next)
        SafeWrite.later(to.path) { SafeWrite.text(to, text) }
    }

    private val listenState = MutableStateFlow(true)
    val listening: StateFlow<Boolean> get() = listenState
    private val levelsState = MutableStateFlow(Levels())
    val levels: StateFlow<Levels> get() = levelsState
    private val latencyState = MutableStateFlow(0)
    val latencyMs: StateFlow<Int> get() = latencyState
    /** The phone's own copy of this session (see [SessionCapture]); clips are timed against it. */
    @Volatile private var capture: SessionCapture? = null
    @Volatile private var lastPcmAt = 0L
    /** the sound stopped coming (the link went): the next packet counts the time away */
    @Volatile private var wasAway = false
    private var nameAskedAt = 0L
    /** the session the person ended, while its last piece is being finished */
    @Volatile private var ending: kotlinx.coroutines.Job? = null
    private val emptyState = MutableStateFlow<String?>(null)
    /** the live session, while it has no sound, no clip and no OBS recording */
    val emptySession: StateFlow<String?> get() = emptyState

    // ---- clips ----
    private val runningClip = MutableStateFlow<Long?>(null)
    /** session time where the running clip starts, or null */
    val clipStart: StateFlow<Long?> get() = runningClip
    private val pendingNote = MutableStateFlow<Pair<String, Clip>?>(null)
    val noteFor: StateFlow<Pair<String, Clip>?> get() = pendingNote
    private val lastSaved = MutableStateFlow<String?>(null)
    val savedMessage: StateFlow<String?> get() = lastSaved

    // ---- alerts and desk ----
    private val alertState = MutableStateFlow<List<Alert>>(emptyList())
    val alerts: StateFlow<List<Alert>> get() = alertState
    private val deskState = MutableStateFlow<List<DeskMessage>>(emptyList())
    val desk: StateFlow<List<DeskMessage>> get() = deskState
    private val deskUnread = MutableStateFlow(0)
    /** Messages from others since the Desk tab was last open. */
    val deskUnreadCount: StateFlow<Int> get() = deskUnread
    @Volatile private var deskOpen = false
    /** The Desk tab is on screen: new messages count as read. */
    private val deskAlert = MutableStateFlow(0)
    /** The most urgent unread line: 0 messages only, 1 an alert, 2 a severe alert. */
    val deskUnreadAlert: StateFlow<Int> get() = deskAlert
    fun setDeskOpen(open: Boolean) { deskOpen = open; if (open) { deskUnread.value = 0; deskAlert.value = 0; reportSeen() } }

    /** Others' messages this phone has told OBS it has seen (so each goes once). */
    private val reportedSeen = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** With Desk open, tell OBS which of the others' messages are on screen: their senders' ticks turn blue. */
    private fun reportSeen() {
        if (!deskOpen) return
        val ids = deskState.value.filter { !it.mine && it.kind == "message" && it.id !in reportedSeen }.map { it.id }
        if (ids.isEmpty()) return
        val c = connection ?: return
        scope.launch {
            val r = c.command("desk.seen", mapOf("ids" to kotlinx.serialization.json.JsonArray(ids.map { JsonPrimitive(it) })))
            if (r?.ok() == true) reportedSeen.addAll(ids)
        }
    }
    private val toastState = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> get() = toastState

    // ---- video ----
    private val videoOn = MutableStateFlow(false)
    val video: StateFlow<Boolean> get() = videoOn
    private val videoFrames = MutableStateFlow(0L)
    val videoFrameCount: StateFlow<Long> get() = videoFrames
    private var videoClient: VideoClient? = null
    private var videoSurface: Surface? = null
    private var videoToken: String? = null

    // stream health: frames dropped in each of the last 30 minutes, oldest first
    private val healthState = MutableStateFlow<List<Int>>(emptyList())
    val health: StateFlow<List<Int>> get() = healthState
    private var minuteTicks = 0
    private var minuteStartDropped = -1

    // alert bookkeeping
    private var silentSince = 0L
    private var lastClipAlertAt = 0L
    private var stopRequestedHere = false
    private val dropHistory = ArrayDeque<Pair<Long, Int>>()
    private var lastDurationSave = 0L

    /** Follows whatever output the phone is using, and reports it. */
    lateinit var router: dev.sharptalons.obsdirector.audio.OutputRouter
        private set

    /** for notifications from elsewhere in the app (Booth) */
    fun appContext(): Context = app

    fun init(context: Context) {
        app = context.applicationContext
        loadSent()
        router = dev.sharptalons.obsdirector.audio.OutputRouter(app).also { it.start() }
        AppLog.stateLine = {
            "link ${linkState.value}, listening ${listenState.value}, clip running ${runningClip.value != null}, " +
                "session ${capture?.id ?: "none"}${capture?.let { " (${it.posMs / 1000} s)" } ?: ""}, " +
                "recording ${statusState.value.recActive}, monitor service ${MonitorService.running}"
        }
        // the output chosen in Settings follows the setting as it changes
        scope.launch { Prefs.settings.collect { router.preferredKey = it.outputPref } }
        scope.launch { alertLoop() }
        scope.launch { clipListLoop() }
        Booth.init()
        // While a clip plays, turn the mix down by the share Settings say (80% unless changed), so
        // the clip can be heard over it; back up when it stops.
        scope.launch {
            kotlinx.coroutines.flow.combine(dev.sharptalons.obsdirector.audio.ClipPlayer.playback, Prefs.settings) { p, s -> p.sounding to s.duckPct }
                .collect { (playing, pct) -> engine?.duck = if (playing) 1f - pct.coerceIn(50, 100) / 100f else 1f }
        }
        // the live session's length and OBS stretches, kept up to date in the store
        scope.launch { while (true) { delay(5000); saveSession(); endIfLongGone() } }
        // a clip left running by mistake: after the set minutes it buzzes and asks, and again each time after
        scope.launch {
            runningClip.collectLatest { start ->
                remindState.value = 0
                if (start == null) return@collectLatest
                var next = 0
                while (true) {
                    delay(1000)
                    val every = Prefs.settings.value.remindMin
                    if (every <= 0) { next = 0; continue }
                    if (next <= 0) next = every
                    val mins = (runningClipMs() / 60_000).toInt()
                    if (mins >= next) {
                        remindState.value = next
                        next += every
                        AppLog.i("clip", "Reminder: a clip has run $mins min.")
                        vibrate(FeedbackTokens.ALERT)
                    }
                }
            }
        }
        recoverClip()
    }

    // ---- a clip that was running when the app stopped ----

    private val runningFile get() = File(app.filesDir, "running-clip.json")

    /** the running clip as last noted on disk */
    private var runningNoted: RunningClip? = null

    /**
     * Notes the running clip on disk, so it is saved even if the app is killed before it ends. Written off this thread,
     * in turn with the clips list: the note of a clip that has ended goes only after the list with that clip is written.
     */
    private fun keepRunning(c: RunningClip?) {
        runningNoted = c
        val f = runningFile
        // the save that has the ended clip
        val list = ClipStore.ticket
        SafeWrite.urgent {
            if (c != null) SafeWrite.text(f, kotlinx.serialization.json.Json.encodeToString(RunningClip.serializer(), c))
            else if (ClipStore.isWritten(list)) f.delete()
        }
    }

    /**
     * The app was closed, killed or switched off while a clip ran: the clip is saved now, ending
     * where the saved sound of its session ends (the sound is written as it comes in, so little
     * or nothing is lost).
     */
    internal fun recoverClip() {
        val f = runningFile
        // a clip running now is noted in the same file: it isn't a left-over one
        if (!f.exists() || runningClip.value != null) return
        val c = runCatching { runningClipFrom(f.readText()) }.getOrNull()
        if (c == null) { SafeWrite.setAside(f); f.delete(); return }
        val r = ClipStore.recordings.value.firstOrNull { it.file == c.session }
        // its recording may yet come back with a rescue
        if (r == null) { if (ClipStore.loadedOk) f.delete(); return }
        if (r.clips.any { it.startMs == c.startMs || it.rebuilt && kotlin.math.abs(it.startMs - c.startMs) <= 15_000 }) { keepRunning(null); return }
        val end = maxOf(c.startMs + 1000, r.durationMs)
        val clip = Clip(ClipStore.newId(), c.startMs, end, name = c.name, number = c.number, recovered = true,
            pc = Prefs.settings.value.lastPcName)
        ClipStore.addClip(r.file, clip)
        keepRunning(null)
        lastSaved.value = "${clip.shortName()} saved after the app closed, ${len(end - c.startMs)} long"
        toast("${clip.shortName()} was running when the app closed. It's saved in Recordings.")
    }

    /** The app's task was swiped away: a running clip is ended and saved before the app goes. */
    fun onAppClosing() {
        // what was waiting for a lost packet goes to disk first, so the clip has all of it
        engine?.repair?.flush()
        endClipIfRunning("closed")
        saveSession()
        SafeWrite.flush(2_000)
    }

    /**
     * Something is going on that leaving the app shouldn't stop: listening, a clip running, a clip
     * or an AAC file playing, or a recording's sound being saved. The bubble shows meanwhile.
     */
    fun busy(): Boolean =
        (listenState.value && linkState.value != LinkState.DISCONNECTED && !lookingState.value) ||
            runningClip.value != null ||
            dev.sharptalons.obsdirector.audio.ClipPlayer.playback.value.playing ||
            aacState.value.isNotEmpty()

    /** Going on besides listening: a clip running, something playing, or a recording's sound being saved. */
    fun busyBesidesListening(): Boolean =
        runningClip.value != null || dev.sharptalons.obsdirector.audio.ClipPlayer.playback.value.playing || aacState.value.isNotEmpty() ||
            SyncManager.syncs.value.values.any { it.state == Sync.FETCHING || it.state == Sync.VERIFYING }

    /** What each recording's clip list looked like the last time it was tried, so Automatically goes once per change. */
    private val sentClipLists = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()
    /** lists the PC said are too long for it: not tried again by itself until they change */
    private val tooLarge = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()

    /** Why a recording's clip list didn't go, for as long as the list is as it was. */
    data class ListFailure(val sigs: Map<String, String>, val words: String)
    private val sendingState = MutableStateFlow<Set<String>>(emptySet())
    /** the recordings whose clip list is on its way */
    val sendingLists: StateFlow<Set<String>> get() = sendingState
    private val failedState = MutableStateFlow<Map<String, ListFailure>>(emptyMap())
    val failedLists: StateFlow<Map<String, ListFailure>> get() = failedState
    /** the marker files this PC takes beside a recording ("xml", "fcpxml" from 0.34) */
    @Volatile private var clipFiles: Set<String> = setOf("edl", "csv")

    /**
     * Keeps each recording's clip list saved beside the recording on the PC: a second after the clips change, and again
     * after a reconnect. Only the device the PC has chosen as controller may send it, so phones don't overwrite each
     * other's lists, and only when Settings say Automatically; otherwise the clip list has its Send and Update keys.
     * The plugin only writes next to recordings OBS made while it was running, and refuses anything else.
     */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private suspend fun clipListLoop() {
        kotlinx.coroutines.flow.combine(ClipStore.recordings, linkState, Prefs.settings, canSendClipListState, ClipStore.rescue) { recs, link, s, can, _ ->
            if (link == LinkState.CONNECTED && can && s.sidecar) recs else null
        }
            .debounce(1500)
            .collect { recs ->
                if (recs == null) return@collect
                val byFile = ClipLists.byFile(recs)
                // a sent recording whose clips are all gone: the PC's old list is replaced by an empty one
                val emptied = recs.flatMap { it.obsFiles() }.distinct().filter { it !in byFile && (sentState.value[it]?.clips ?: 0) > 0 }
                for ((file, clips) in byFile + emptied.associateWith { emptyList<Clip>() }) {
                    val sigs = ClipLists.signatures(clips)
                    if (sentClipLists[file] == sigs || tooLarge[file] == sigs) continue
                    sendList(file, byHand = false)
                }
            }
    }

    /** Send or Update on a clip list: the controller saves it beside the recording; a listener sends theirs to the booth. */
    fun sendClipList(file: String) {
        scope.launch {
            if (connection == null || linkState.value != LinkState.CONNECTED) { toast("Connect to the PC first."); return@launch }
            sendList(file, byHand = true)
        }
    }

    /** Send, Update or Try again for several recordings: one after another, with one toast at the end. */
    fun sendClipLists(files: List<String>) {
        scope.launch {
            if (connection == null || linkState.value != LinkState.CONNECTED) { toast("Connect to the PC first."); return@launch }
            // all on their way from the start, so the one line says so until the last is done
            val going = synchronized(sendingState) { files.filter { it !in sendingState.value }.onEach(::begin) }
            if (going.isEmpty()) { toast("The clip list is on its way."); return@launch }
            var wrong: String? = null
            val left = going.toMutableList()
            try {
                for (file in going) {
                    val words = sendList(file, byHand = true, quiet = true)
                    if (wrong == null) wrong = words
                    left -= file
                    end(file)
                }
            } finally { left.forEach(::end) }
            toast(wrong ?: if (canSendClipListState.value) "Clip lists saved beside the recordings on ${pcState.value?.name ?: "the PC"}." else "On the booth, under your name.")
        }
    }

    private fun begin(file: String) = synchronized(sendingState) {
        senders[file] = (senders[file] ?: 0) + 1
        sendingState.value = sendingState.value + file
    }

    private fun end(file: String) = synchronized(sendingState) {
        val left = (senders[file] ?: 1) - 1
        if (left > 0) senders[file] = left else { senders.remove(file); sendingState.value = sendingState.value - file }
    }

    /** how many sends of each recording's list are under way or waiting their turn */
    private val senders = HashMap<String, Int>()

    /**
     * One recording's list to the PC. It counts as sent only once the PC has answered that it has it. Returns why it didn't
     * go, or null. [quiet]: one of several, which say it all once ([sendClipLists]).
     */
    private suspend fun sendList(file: String, byHand: Boolean, quiet: Boolean = false): String? {
        val say = { words: String -> if (byHand && !quiet) toast(words) }
        // a list still being put back together would take clips and notes off the PC's
        if (listsHeld()) { val words = "Your recordings are still being checked. Try again in a moment."; say(words); return words }
        // nothing to say about a recording that never had a list
        if (ClipLists.of(ClipStore.recordings.value, file).isEmpty() && file !in sentState.value) return null
        if (connection == null) return ClipLists.why("not_connected", controller = canSendClipListState.value)
        synchronized(sendingState) {
            // a tap is never silent. The loop's own send waits its turn: there may be a change since
            if (byHand && !quiet && file in sendingState.value) { toast("The clip list is on its way."); return null }
            begin(file)
        }
        var clips: List<Clip>? = null
        var sigs: Map<String, String> = emptyMap()
        // taken when this send's turn comes, so it is the newest
        val take: () -> List<Clip>? = {
            val now = ClipLists.of(ClipStore.recordings.value, file)
            sigs = ClipLists.signatures(now)
            if (!byHand && sentClipLists[file] == sigs) null else now.also { clips = it; sentClipLists[file] = sigs }
        }
        try {
            var sent = if (canSendClipListState.value) clipFilesOnPc.send(file, take) else clipFilesOnPc.inTurn(file) {
                val own = take() ?: return@inTurn ListSent(null)
                val res = connection?.let { submitList(it, file, own) }
                ListSent(if (res?.ok() == true) null else res?.get("error")?.jsonPrimitive?.content ?: "not_connected")
            }
            // the PC takes this phone for its controller after all
            if (sent.error == "use_sync") sent = clipFilesOnPc.send(file) { clips ?: take() }
            val going = clips ?: return null
            val error = sent.error
            // lost on the way, or no booth list to be had: tried again on the next change or reconnect
            if (sent.booth && error != "too_large" || error == "not_connected" || error == "timeout" || error == "disconnected") sentClipLists.remove(file)
            if (error == "too_large") tooLarge[file] = sigs
            if (error == null) {
                tooLarge.remove(file)
                markSent(file, going)
                failedState.value = failedState.value - file
                if (canSendClipListState.value) {
                    val pcName = pcState.value?.name ?: "the PC"
                    for (r in ClipStore.recordings.value) if (file in r.obsFiles() && r.savedOnPc != pcName) ClipStore.update(r.file) { it.copy(savedOnPc = pcName) }
                }
                say(if (canSendClipListState.value) "Clip list saved beside the recording on ${pcState.value?.name ?: "the PC"}." else "On the booth, under your name.")
                return null
            } else {
                val words = ClipLists.why(error, controller = canSendClipListState.value)
                failedState.value = failedState.value + (file to ListFailure(sigs, words))
                say(words)
                return words
            }
        } finally {
            end(file)
        }
    }

    private suspend fun submitList(conn: Connection, file: String, clips: List<Clip>): JsonObject =
        conn.command("list.submit", mapOf("file" to JsonPrimitive(file), "clips" to kotlinx.serialization.json.JsonArray(clips.map { Booth.clipJson(it) })))

    /** The files beside the recording, from [view]; "too long" without sending when the PC couldn't take them. */
    private suspend fun writeFiles(conn: Connection, file: String, view: List<Clip>, recs: List<Recording>): JsonObject {
        val data = ClipListData(file, view, ClipLists.length(recs, file), Booth.pictures.value[file], SyncManager.trueLength(file))
        val files = LinkedHashMap<String, String>()
        files["edl"] = Exporter.edl(data)
        files["csv"] = Exporter.csv(data)
        if ("xml" in clipFiles) files["xml"] = Exporter.xml(data, Exporter.URL_TOKEN)
        if ("fcpxml" in clipFiles) files["fcpxml"] = Exporter.fcpxml(data, Exporter.URL_TOKEN)
        if (!ClipLists.fits(files)) return buildJsonObject { put("ok", false); put("error", "too_large") }
        return conn.command("clips.write", mapOf("file" to JsonPrimitive(file)) + files.mapValues { JsonPrimitive(it.value) })
    }

    /** recordings whose files were last written with clips in them */
    private val listsWritten = WrittenLists { File(app.filesDir, "written-lists.json") }

    private val clipFilesOnPc = ClipFiles(object : ListPc {
        override suspend fun sync(file: String, clips: List<Clip>): BoothAnswer {
            val conn = connection
            if (conn == null || linkState.value != LinkState.CONNECTED) return BoothAnswer.Failed("disconnected")
            val refused = conn.tooLarge
            // the recording's frame rate, if it isn't known yet: the files count their times in it
            if (Booth.pictures.value[file] == null) Booth.fetch(file)
            if (!linked()) return BoothAnswer.Failed("disconnected")
            // the booth list first (0.18 on): the controller's clips go on it, and the files beside the
            // recording then hold the whole official list, with others' accepted clips
            val answer = Booth.sync(file, clips)
            return if (conn.tooLarge != refused) BoothAnswer.Failed("too_large") else answer
        }

        override suspend fun write(file: String, view: List<Clip>): String? {
            val res = writeFiles(connection ?: return "not_connected", file, view, ClipStore.recordings.value)
            return if (res.ok()) null else res["error"]?.jsonPrimitive?.content ?: "failed"
        }

        override fun stamp(file: String): Any? = Booth.pictures.value[file]
        override fun linked() = linkState.value == LinkState.CONNECTED && Booth.welcomed
    }, had = { it in listsWritten || (sentState.value[it]?.clips ?: 0) > 0 }, keep = listsWritten::set)

    /** The booth list's official clips, as the editor's files take them. */
    internal fun officialView(list: List<BoothClip>) = list.filter { it.state == "official" }.map { b ->
        Clip(id = b.id, startMs = b.fromMs, endMs = b.toMs, note = b.title, tags = b.tags, number = b.n, skips = b.skips)
    }

    /**
     * The controller saves the official list beside the recording again whenever it changes, also
     * when it accepts or joins others' clips (without syncing, which would change it once more).
     * That is the booth's doing: this phone's own list is as up to date as it was.
     */
    fun writeOfficial(file: String, list: List<BoothClip>) {
        fun now() = !listsHeld() && canSendClipListState.value && Prefs.settings.value.sidecar && linkState.value == LinkState.CONNECTED
        if (!now() || connection == null) return
        // too large once: not tried again while this phone's list of it is the same
        tooLarge[file]?.let { if (it == ClipLists.signatures(ClipLists.of(ClipStore.recordings.value, file))) return else tooLarge.remove(file) }
        scope.launch { clipFilesOnPc.official(file) { if (now()) officialView(Booth.lists.value[file] ?: list) else null } }
    }

    /** The PC's address, for downloads from its web port. */
    fun pcAddress(): String = pcState.value?.ip ?: Prefs.settings.value.lastIp

    const val NOT_CONTROLLER_CLIP_LIST = "Only the device that controls OBS can send the clip list."

    /** where the message's Open key goes, when it has one (a Recordings link) */
    @Volatile var toastOpen: String? = null
        private set
    /** the message's own key and what it does, when it has one */
    @Volatile var toastAction: Pair<String, () -> Unit>? = null
        private set
    fun toast(msg: String, open: String? = null, action: Pair<String, () -> Unit>? = null) {
        AppLog.i("toast", msg); toastOpen = open; toastAction = action; toastState.value = msg
    }
    fun clearToast() { toastState.value = null }

    // =============================================================== connect

    /** Connect to [target]. The first time, OBS asks someone at the PC to press Allow. */
    fun connect(target: FoundPc, pin: String? = null) {
        statusSeenState.value = false
        AppLog.i("link", "Connecting to ${target.name}.")
        disconnect(keepError = false, byChoice = false)
        val s = Prefs.settings.value
        val same = isLastPc(s, target.id, target.ip)
        val known = same && s.lastPcKnown
        waitingFor = known
        pcState.value = target
        linkError.value = null
        linkState.value = LinkState.CONNECTING
        welcomed = false
        sentClipLists.clear(); clipFilesOnPc.forgetWritten()
        failedState.value = emptyMap(); tooLarge.clear()
        clipFiles = setOf("edl", "csv")
        listenState.value = s.autoListen
        Prefs.update { it.copy(lastIp = target.ip, lastPort = target.port, lastPcName = target.name, lastPcKnown = known,
            lastPcId = target.id.ifBlank { if (same) s.lastPcId else "" }, disconnectedByChoice = false) }

        pinAskState.value = null
        // nothing of the last PC's recording may show as this one's: unknown until this PC says
        statusState.value = Status()
        // a late answer of a connection that was cancelled or replaced changes nothing
        var self: Connection? = null
        fun mine() = self != null && connection === self
        val conn = Connection(target.ip, target.port, s.deviceId, s.deviceName, pin = pin, keepTrying = known, listener = object : Connection.Listener {
            override fun onWelcome(info: JsonObject) { if (mine()) onWelcomed(info) }
            override fun onMessage(msg: JsonObject) { if (mine()) onPluginMessage(msg) }
            override fun onLost(reason: String) { if (mine()) onLinkLost(Connection.closedByPc(reason)) }
            override fun onPending(message: String) { if (mine()) { lookingState.value = false; approvalState.value = message } }
            override fun onRejected(message: String, code: String) {
                if (!mine()) return
                AppLog.w("link", "The PC refused this phone: $message")
                approvalState.value = null
                lookingState.value = false
                finder.stop()
                // an alarm still held back is due: the PC that answered won't have this phone
                if (pendingAlarm?.isActive == true) { pendingAlarm?.cancel(); lostAlarm() }
                // the PC wants the booth's PIN: ask for it, then connect again with it
                if (code == "pin_needed" || code == "pin_wrong") pinAskState.value = message
                if (code == "pin_wrong") pinWrongState.value++
                linkError.value = message
                linkState.value = LinkState.DISCONNECTED
                stopAudio()
                MonitorService.stop(app)
            }
            override fun onRetry(attempt: Int) {
                if (!mine()) return
                retries.value = attempt
                // both ports tried, and neither answered
                if (known && !welcomed && attempt >= 2) { lookingState.value = true; followPc() }
            }
        })
        self = conn
        conn.autoReconnect = s.autoReconnect
        connection = conn
        conn.start()
    }

    /** Connects again to the same PC with the booth's PIN, as asked. */
    fun sendPin(pin: String) {
        val target = pcState.value ?: return
        AppLog.i("link", "Trying the booth PIN with ${target.name}.")
        connect(target, pin)
    }

    fun cancelPin() { pinAskState.value = null }

    /** [byChoice]: the person asked for it, so the app doesn't connect again by itself. */
    fun disconnect(keepError: Boolean = false, byChoice: Boolean = true) {
        if (connection != null) {
            AppLog.i("link", "Disconnected from the PC by this phone.")
            if (byChoice) Prefs.update { it.copy(disconnectedByChoice = true) }
        }
        if (byChoice) putOff = false
        pendingAlarm?.cancel()
        lookingState.value = false
        obsAwayAt = 0
        if (::app.isInitialized) finder.stop()
        connection?.close()
        connection = null
        endClipIfRunning("disconnect")
        stopVideo()
        stopAudio()
        endSession()
        Booth.onLost()
        linkState.value = LinkState.DISCONNECTED
        approvalState.value = null
        obsClosedState.value = false
        if (!keepError) linkError.value = null
        alertState.value = emptyList()
        if (::app.isInitialized) MonitorService.stop(app)
    }

    /** The app came to the front: the PC used last is connected to by itself, unless the person has said no. */
    fun appFront() {
        val again = putOff
        putOff = false
        val s = Prefs.settings.value
        if (linkState.value != LinkState.DISCONNECTED) return
        if (connectsByItself(s, again, refused = linkError.value != null || pinAskState.value != null)) connectLast()
    }

    /** The app left the front: looking stops (there is nothing to keep running for) and starts again at the front. */
    fun appBack() {
        if (!waitingFor || welcomed || linkState.value != LinkState.CONNECTING || approvalState.value != null) return
        disconnect(byChoice = false)
        putOff = true
    }

    /** While the link is down: the PC may have another address now, which its beacon says. */
    private fun followPc() {
        val id = Prefs.settings.value.lastPcId
        if (id.isBlank()) return
        finder.follow(id) { ip ->
            val c = connection ?: return@follow
            if (linkState.value == LinkState.CONNECTED || c.peerHost == ip) return@follow
            AppLog.i("link", "The PC is at another address now.")
            c.moveTo(ip)
            pcState.value = pcState.value?.copy(ip = ip)
        }
    }

    private fun onWelcomed(info: JsonObject) {
        welcomed = true
        lookingState.value = false
        pendingAlarm?.cancel()
        finder.stop()
        val host = connection?.peerHost
        if (host != null) {
            Prefs.update { it.copy(lastIp = host, lastPcKnown = true) }
            pcState.value = pcState.value?.copy(ip = host)
            finder.learn(host) { id -> Prefs.update { if (it.lastIp == host) it.copy(lastPcId = id) else it } }
        }
        approvalState.value = null
        // what OBS was doing before a lost connection, or before it was closed, is not what it is doing now
        statusSeenState.value = false
        // plugins before the controller was added don't say, and let every device control
        canControlState.value = info["canControl"]?.jsonPrimitive?.content != "false"
        // plugins before 0.17 don't say, and take the clip list from any device that may control
        canSendClipListState.value = info["canSendClipList"]?.jsonPrimitive?.content?.let { it == "true" } ?: canControlState.value
        canSendListsState.value = info["canSendLists"]?.jsonPrimitive?.content == "true"
        hasControllerState.value = info["hasController"]?.jsonPrimitive?.content?.let { it == "true" } ?: canSendClipListState.value
        usersState.value = info["users"]?.jsonPrimitive?.content == "true"
        clipFiles = runCatching { info["clipFiles"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet() }.getOrDefault(setOf("edl", "csv"))
        obsClosedState.value = info["obsClosed"]?.jsonPrimitive?.content == "true"
        pluginVersion = info["plugin"]?.jsonPrimitive?.content ?: ""
        val name = info["pc"]?.jsonPrimitive?.content
        // Remember the PC's real name, so a PC typed in by address shows its name next time.
        if (!name.isNullOrBlank()) Prefs.update { it.copy(lastPcName = name) }
        pcState.value = pcState.value?.copy(name = name ?: pcState.value?.name ?: "OBS PC", plugin = pluginVersion,
            obs = info["obs"]?.jsonPrimitive?.content ?: "")
        val wasLost = linkState.value == LinkState.LOST
        if (wasLost) clearAlert("net")
        // with OBS closed nothing is listened to, so nothing says it is back
        if (wasLost && !obsClosedState.value) {
            if (Prefs.settings.value.resumeListen && listenWasOn) listenState.value = true
            if (obsAwayAt != 0L) {
                reconnectedGap.value = SystemClock.elapsedRealtime() - obsAwayAt
                scope.launch { delay(5000); reconnectedGap.value = 0 }
                val gap = reconnectedGap.value / 1000
                chatNote(DeskMessage("note-${System.currentTimeMillis()}", false, "Reconnected after ${gap / 60}:${"%02d".format(gap % 60)}. Listening again.", kind = "note"))
            }
        }
        if (!obsClosedState.value) obsAwayAt = 0
        linkState.value = LinkState.CONNECTED
        Booth.onWelcome(info) // after CONNECTED: it asks the PC for its lists and jobs at once
        RescueRun.onConnected()
        AppLog.i("link", "Connected to ${pcState.value?.name ?: "the PC"}, plugin $pluginVersion${if (wasLost) " (back after the connection was lost)" else ""}.")
        retries.value = 0
        MonitorService.start(app)
        if (obsClosedState.value) {
            // nothing to hear or record until OBS is open; the clip list and videos still work
            AppLog.i("link", "OBS is closed on ${pcState.value?.name ?: "the PC"}; the OBS Director PC app is answering.")
            return
        }
        startAudio()
        scope.launch {
            loadDeskHistory()
            // what the PC has made since, and any sync that was cut short
            SyncManager.onConnected()
            if (Prefs.settings.value.deskPresence) deskFeed("${Prefs.settings.value.deviceName} connected")
        }
    }

    private var listenWasOn = true

    private fun onLinkLost(orderly: Boolean) {
        if (linkState.value != LinkState.CONNECTED) return
        val wasClosed = obsClosedState.value
        // what a real loss would put at risk, noted before the clip is ended below
        val wait = alarmCanWait(orderly, Prefs.settings.value.autoReconnect, clipRunning = runningClip.value != null,
            recording = !wasClosed && statusState.value.recActive)
        SyncManager.onDisconnected()
        Booth.onLost()
        lostSince.value = SystemClock.elapsedRealtime()
        AppLog.w("link", "Connection to the PC lost. Clip running: ${runningClip.value != null}.")
        linkState.value = LinkState.LOST
        listenWasOn = listenState.value
        // the PC can't send lost packets again now: save what was waiting at once, so a clip
        // ended by the drop is whole and playable straight away, without reconnecting
        engine?.repair?.flush()
        endClipIfRunning("net")
        stopVideo()
        stopAudio()
        saveSession()
        if (!wasClosed) obsAwayAt = lostSince.value
        // closed by the PC with nothing running is most likely OBS closing or opening: wait for who answers next
        if (wait) pendingAlarm = scope.launch { delay(CHANGE_OVER_MS); lostAlarm() }
        else lostAlarm()
        if (Prefs.settings.value.autoReconnect) followPc()
    }

    private fun lostAlarm() {
        if (linkState.value != LinkState.LOST) return
        vibrate(FeedbackTokens.LINK_LOST)
        raise(Alert("net", true, "Connection to ${pcState.value?.name ?: "the PC"} lost.",
            "Listening paused. The recording carries on at the PC. " +
                if (Prefs.settings.value.autoReconnect) "Reconnecting…" else "Reconnect from Settings."))
    }

    // =============================================================== plugin messages

    private fun onPluginMessage(msg: JsonObject) {
        when (msg["type"]?.jsonPrimitive?.content) {
            "status" -> onStatus(Protocol.parseStatus(msg, SystemClock.elapsedRealtime()))
            "event" -> {
                val d = runCatching { msg["data"]?.jsonObject }.getOrNull() ?: JsonObject(emptyMap())
                onEvent(msg["event"]?.jsonPrimitive?.content ?: "", d)
            }
        }
    }

    private fun onStatus(s: Status) {
        val prev = statusState.value
        statusState.value = s
        statusSeenState.value = true
        if (!s.recActive) stoppingState.value = 0
        // a new recording: marked "Sync when it stops" if Settings say so
        if (s.recActive && s.file.isNotEmpty() && (!prev.recActive || prev.file != s.file)) SyncManager.onRecordingStarted(s.file)
        if (s.recActive && s.file.isNotEmpty()) {
            if (prev.file != s.file || !prev.recActive) ClipStore.ensure(s.file, live = true)
            if (s.fileTimeMs - lastDurationSave > 15_000 || s.fileTimeMs < lastDurationSave) {
                lastDurationSave = s.fileTimeMs
                ClipStore.update(s.file) { it.copy(durationMs = s.fileTimeMs) }
            }
        }
        if (prev.recActive && !s.recActive) onRecordingEnded(prev.file, prev.fileTimeMs)
        // clips made while OBS isn't recording take the name OBS would give next; it moves on once OBS has recorded
        if (prev.recActive != s.recActive) idleName = null
        synchronized(dropHistory) {
            dropHistory.addLast(SystemClock.elapsedRealtime() to s.dropped)
            while (dropHistory.size > 300) dropHistory.removeFirst()
        }
    }

    private fun onEvent(name: String, d: JsonObject) {
        if (Booth.onEvent(name, d)) return
        when (name) {
            // the desk chose another device to control the recording, or let every device
            "control" -> {
                val can = d["canControl"]?.jsonPrimitive?.content != "false"
                val list = d["canSendClipList"]?.jsonPrimitive?.content?.let { it == "true" } ?: can
                canControlState.value = can
                // the new controller sends its whole list again; one that lost control stops sending
                if (list && !canSendClipListState.value) { sentClipLists.clear(); clipFilesOnPc.forgetWritten() }
                canSendClipListState.value = list
                d["canSendLists"]?.jsonPrimitive?.content?.let { canSendListsState.value = it == "true" }
                d["hasController"]?.jsonPrimitive?.content?.let { hasControllerState.value = it == "true" }
                AppLog.i("control", if (can) "This phone may start and stop the recording." else "Another device now controls the recording.")
                toast(when {
                    list -> "This phone now controls OBS and sends the clip list."
                    can -> "Every device can start and stop the recording. No clip list is sent until the PC chooses a controller."
                    else -> "Another device now controls the recording."
                })
            }
            "record.stopped" -> {
                val by = d["by"]?.jsonPrimitive?.content ?: ""
                val mine = stopRequestedHere || by == Prefs.settings.value.deviceName
                // a receipt for the most important tap of the evening: how long, and where it went
                val file = d["file"]?.jsonPrimitive?.content?.ifBlank { null } ?: stoppingFile.ifBlank { statusState.value.file }
                val length = if (stopRequestedHere && stoppingLengthMs > 0) stoppingLengthMs else statusState.value.fileTimeMs
                lastStopState.value = StopReceipt(length, file)
                stoppingFile = ""; stoppingLengthMs = 0
                if (stopRequestedHere) {
                    val pcName = pcState.value?.name ?: "the PC"
                    toast("Recording stopped · ${tc(length)} · saved on $pcName")
                    chatNote(DeskMessage("note-${System.currentTimeMillis()}", false,
                        "You stopped the recording at ${tc(length)}. " + (if (file.isNotBlank()) "Saved on $pcName as $file." else "It is saved on $pcName."), kind = "note"))
                }
                stoppingState.value = 0
                stopRequestedHere = false
                // its sound, saved to this phone straight away, if Recordings says so
                // a recording marked "Sync when it stops": the PC makes its copy and SyncManager fetches it
                if (file.isNotBlank()) SyncManager.onRecordingStopped(file)
                if (!mine && Prefs.settings.value.alertRecStop) {
                    raise(Alert("rec", true, "Recording stopped on the OBS PC.",
                        if (by.isNotEmpty()) "$by stopped it, not this device." else "It wasn't from this device.",
                        deskText = "Recording stopped, please check", offerStartRecording = true))
                }
            }
            "record.started" -> { clearAlert("rec"); lastStopState.value = null }
            "aac.progress" -> {
                val file = d["file"]?.jsonPrimitive?.content ?: return
                val job = aacState.value[file] ?: return
                if (job.stage == "converting") setAac(file, job.copy(percent = d["percent"]?.jsonPrimitive?.content?.toIntOrNull() ?: job.percent))
            }
            "aac.ready" -> {
                SyncManager.onAacReady(d)
                val file = d["file"]?.jsonPrimitive?.content ?: return
                if (aacState.value[file]?.stage == "converting") downloadAac(file, d)
            }
            "aac.failed" -> {
                val file = d["file"]?.jsonPrimitive?.content ?: return
                SyncManager.onAacFailed(file)
                if (aacState.value[file]?.stage == "converting") failAac(file, d["error"]?.jsonPrimitive?.content ?: "")
            }
            "desk.message" -> {
                val m = chatMessage(d) ?: return
                val list = deskState.value
                if (list.any { it.id == m.id }) {
                    // our own message coming back: it reached OBS
                    deskState.value = list.map { if (it.id == m.id) it.copy(at = m.at, state = if (m.state == "seen" || it.state == "seen") "seen" else "sent",
                        seenBy = if (m.seenBy.size > it.seenBy.size) m.seenBy else it.seenBy) else it }
                } else {
                    deskState.value = (list + m).takeLast(500)
                    if (!m.mine) {
                        reportSeen()
                        if (!deskOpen) deskUnread.value = deskUnread.value + 1
                        vibrate(FeedbackTokens.MESSAGE)
                        if (!deskOpen) Notifier.desk(app, "${m.from}: ${m.text}")
                    }
                }
            }
            "desk.seen" -> {
                val ids = (d["ids"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it.jsonPrimitive.content }?.toSet() ?: return
                val at = d["at"]?.jsonPrimitive?.content?.toDoubleOrNull()?.toLong() ?: System.currentTimeMillis()
                // from an older plugin there's no name: the desk saw it
                val by = DeskSeer(d["by"]?.jsonPrimitive?.content ?: "OBS desk", d["desk"]?.jsonPrimitive?.content != "false", at)
                deskState.value = deskState.value.map {
                    if (it.mine && it.id in ids) it.copy(state = "seen", seenAt = it.seenAt ?: at,
                        seenBy = if (it.seenBy.any { s -> s.name == by.name && s.desk == by.desk }) it.seenBy else it.seenBy + by)
                    else it
                }
            }
        }
    }

    /** A recording stopping doesn't touch a running clip: clips are timed on the session, not the file. */
    private fun onRecordingEnded(file: String, durationMs: Long) {
        // an entry from before 0.9.0, still marked as recording
        if (file.isNotEmpty()) ClipStore.recordings.value.firstOrNull { it.file == file && !it.session }?.let {
            ClipStore.update(file) { r -> r.copy(live = false, durationMs = durationMs) }
        }
    }

    // =============================================================== audio

    private fun startAudio() {
        if (engine == null) {
            engine = AudioEngine { pcm, fileTimeUs, recording, gap -> onPcm(pcm, fileTimeUs, recording, gap) }.also { e ->
                e.volume = Loudness.gain(Prefs.settings.value.volumePct)
                e.router = router
                e.listening = listenState.value
                // what you hear: a lost packet is a dropout, counted for the Wi-Fi line as it happens
                e.onLost = { n ->
                    lastDropoutAt = SystemClock.elapsedRealtime()
                    synchronized(dropoutTimes) { repeat(minOf(n, 200)) { dropoutTimes.addLast(SystemClock.elapsedRealtime()) } }
                }
                // the saved copy: lost packets are asked for again, so clips stay whole
                e.onAsk = { from, count -> askAgain(from, count) }
                scope.launch { e.levels.collect { levelsState.value = it } }
                scope.launch { e.latencyMs.collect { latencyState.value = it } }
            }
        }
        val port = engine!!.start()
        scope.launch {
            val r = connection?.command("audio.start", mapOf("port" to JsonPrimitive(port)))
            if (r != null && !r.ok()) toast(errorWords(r["error"]?.jsonPrimitive?.content))
            // a plugin from 0.9.3 on can send lost packets again
            resendSupported = r?.data()?.get("resend")?.jsonPrimitive?.content == "true"
        }
    }

    /** Whether the PC can send lost packets again (plugin 0.9.3 and later). */
    @Volatile private var resendSupported = false

    /**
     * Asks the PC for packets [from] .. [from] + [count] − 1 again and puts them back in the saved
     * copy of the mix. The request goes over the control connection, which doesn't lose things, so
     * a gap the Wi-Fi made is usually filled within a second; it is tried three times.
     */
    private fun askAgain(from: Long, count: Int) {
        if (!resendSupported) return
        scope.launch(Dispatchers.IO) {
            repeat(3) {
                val r = connection?.command("audio.resend", mapOf("from" to JsonPrimitive(from), "count" to JsonPrimitive(count))) ?: return@launch
                if (r.ok()) {
                    val b64 = r.data()?.get("packets")?.jsonPrimitive?.content ?: return@launch
                    val bytes = android.util.Base64.decode(b64, android.util.Base64.NO_WRAP)
                    val repair = engine?.repair ?: return@launch
                    var off = 0
                    while (off < bytes.size) {
                        val len = minOf(PACKET_BYTES, bytes.size - off)
                        AudioEngine.decode(bytes, off, len)?.let { p -> repair.resent(p.seq, p.pcm, p.fileTimeUs, p.recording) }
                        off += PACKET_BYTES
                    }
                    return@launch
                }
                val err = r["error"]?.jsonPrimitive?.content
                if (err == "unknown_command") { resendSupported = false; return@launch }
                if (err == "not_connected" || err == "not_listening") return@launch
                delay(500)
            }
        }
    }
    private val PACKET_BYTES = 24 + AudioEngine.FRAMES_PER_PACKET * AudioEngine.CHANNELS * 2

    private fun stopAudio() {
        wasAway = true
        nameAskedAt = 0
        engine?.stop()
        engine = null
        levelsState.value = Levels()
        // no sound runs now, so there is no delay to show until the next sound has measured it
        latencyState.value = 0
    }

    /** Set when the clip editor switched listening off: Monitor switches it back on when it shows again. */
    @Volatile var resumeListening = false

    fun setListening(on: Boolean) {
        resumeListening = false
        AppLog.i("audio", "Listening turned ${if (on) "on" else "off"}.")
        listenState.value = on
        // switched while the connection is lost: that is what comes back at reconnect
        if (linkState.value == LinkState.LOST) listenWasOn = on
        engine?.listening = on
    }

    /** 1–100% on the loudness scale. Heard at once while dragging; saved with [save]. */
    fun setVolume(percent: Int, save: Boolean = true) {
        val p = percent.coerceIn(1, 100)
        engine?.volume = Loudness.gain(p)
        if (save) Prefs.update { it.copy(volumePct = p) }
    }

    /** Audio thread: hand packets to the session recorder for the recording they belong to. */
    /** Hours of recording the OBS PC's disk still has room for, at the current bitrate; null if unknown. */
    fun diskHoursLeft(s: Status): Double? {
        val bytesPerSec = if (s.fileTimeMs > 10_000) s.recBytes * 1000.0 / s.fileTimeMs else 0.0
        if (bytesPerSec <= 0 || s.diskFreeMb < 0) return null
        return s.diskFreeMb * 1048576.0 / bytesPerSec / 3600.0
    }

    /** Frames the stream dropped in the last minute, or null before there's enough history to say. */
    fun droppedLastMinute(s: Status): Int? {
        if (!s.streamActive) return null
        val history = synchronized(dropHistory) { dropHistory.toList() }
        if (history.size <= 2) return null
        val minuteAgo = history.firstOrNull { it.first >= SystemClock.elapsedRealtime() - 60_000 } ?: history.first()
        return (s.dropped - minuteAgo.second).coerceAtLeast(0)
    }

    // Wi-Fi quality: every audio gap (packets that never arrived) is a dropout.
    private val dropoutTimes = ArrayDeque<Long>()

    /** Audio dropouts in the last minute, for the Wi-Fi quality line. */
    fun dropoutsLastMinute(): Int = synchronized(dropoutTimes) {
        val cutoff = SystemClock.elapsedRealtime() - 60_000
        while (dropoutTimes.isNotEmpty() && dropoutTimes.first() < cutoff) dropoutTimes.removeFirst()
        dropoutTimes.size
    }

    private fun onPcm(pcm: ShortArray, fileTimeUs: Long, recording: Boolean, gap: Boolean) {
        val now = SystemClock.elapsedRealtime()
        // a name only while the status says it is recording: else it is the last recording's
        val file = statusState.value.let { if (it.recActive) it.file else "" }
        val named = if (statusSeenState.value) file else ""
        val fileMs = fileTimeUs / 1000
        var cap = capture
        var skip = 0L
        if (cap != null && (wasAway || now - lastPcmAt > Sessions.BREAK_MS)) {
            val wall = now - lastPcmAt
            val spans = cap.spans()
            // whether it goes on may hang on the file's name, which the status brings a moment later
            if (wall > Sessions.BREAK_MS && recording && named.isEmpty() && spans.isNotEmpty() && askName(now)) return
            // back after a long time away, and not in the same recording: that was another session
            if (wall > Sessions.BREAK_MS && !Sessions.sameRecording(spans, cap.posMs, wall, recording, named, fileMs)) { endSession(); cap = null }
            else skip = Sessions.awayMs(spans, cap.posMs, wall, recording, named, fileMs)
        }
        if (cap == null) {
            // the session just ended by the person is still being put away
            if (ending?.isActive == true) return
            val wallNow = System.currentTimeMillis()
            val recs = ClipStore.recordings.value
            if (recording && named.isEmpty() && Sessions.resumable(recs, wallNow, false, "", 0) == null &&
                recs.any { it.session && it.obs.isNotEmpty() } && askName(now)) return
            val old = Sessions.resumable(recs, wallNow, recording, named, fileMs)
            if (old != null) {
                cap = reopenSession(old)
                skip = Sessions.awayMs(old.obs, cap.posMs, wallNow - Sessions.lastAt(old), recording, named, fileMs)
            } else cap = beginSession()
        }
        nameAskedAt = 0
        wasAway = false
        lastPcmAt = now
        if (skip > 0) {
            cap.skip(skip)
            scope.launch(Dispatchers.IO) { saveSession(withEnvelope = true) }
        }
        cap.write(pcm, gap, recording, file, fileMs)
    }

    /** Whether to wait a little more for the status to name the recording. */
    private fun askName(now: Long): Boolean {
        if (nameAskedAt == 0L) nameAskedAt = now
        return now - nameAskedAt < NAME_ASK_MS
    }

    /** A new session starts with the first sound after connecting. */
    private fun beginSession(): SessionCapture {
        val id = "session-" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
        ClipStore.startSession(id)
        AppLog.i("session", "Session $id started.")
        val cap = SessionCapture(id, ClipStore.sessionsDir, true) { saveSession(withEnvelope = true); dropSilence(id) }
        capture = cap
        emptyState.value = id
        return cap
    }

    /** The session [r], ended a while ago, is the live one again. */
    private fun reopenSession(r: Recording): SessionCapture {
        ClipStore.reopen(r.file)
        AppLog.i("session", "Session ${r.file} goes on.")
        val cap = SessionCapture(r.file, ClipStore.sessionsDir, true, r) { saveSession(withEnvelope = true); dropSilence(r.file) }
        capture = cap
        emptyState.value = null
        return cap
    }

    /** Writes the live session's length, OBS stretches and audio pieces to the store (and its loudness, now and then). */
    private fun saveSession(withEnvelope: Boolean = false) {
        val cap = capture ?: return
        val spans = cap.spans(); val segs = cap.segments(); val pos = cap.posMs
        val lastAt = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - lastPcmAt)
        var empty = false
        ClipStore.update(cap.id) { r ->
            empty = r.clips.isEmpty() && spans.isEmpty() && runningClip.value == null && !cap.heardSound()
            r.copy(durationMs = pos, obs = spans, segments = segs.filterNot { it.name in r.silence?.files.orEmpty() },
                envelope = if (withEnvelope) cap.envelope() else r.envelope, sessionGaps = cap.sessionGaps(), away = cap.away(), lastAt = lastAt)
        }
        emptyState.value = cap.id.takeIf { empty && capture === cap }
    }

    /** Lets go of silent pieces at the start of the live session, so they never build up. Not on the audio thread. */
    private fun dropSilence(id: String) {
        val cap = capture?.takeIf { it.id == id } ?: return
        val played = dev.sharptalons.obsdirector.audio.ClipPlayer.playback.value
        if (played.playing && played.key == "session:$id") return
        val r = ClipStore.recordings.value.firstOrNull { it.file == id } ?: return
        val pos = cap.posMs
        // the running clip, one Cancel can bring back, and what "the last 30 seconds" would take
        val from = listOfNotNull(runningClip.value, cancelled?.startMs, pos - Prefs.settings.value.clipLastSec * 1000L - 15_000).min()
        val cut = Quiet.cuttable(cap.envelope(), cap.segments(), Quiet.held(r.copy(obs = cap.spans())) + listOf(from..Long.MAX_VALUE / 4), false, pos)
        if (cut.isEmpty()) return
        val bytes = cut.sumOf { File(ClipStore.sessionsDir, it.name).length() }
        val names = cut.mapTo(HashSet()) { it.name }
        ClipStore.update(id) { x ->
            Quiet.without(x.copy(segments = cap.segments()), cut, bytes).also { cap.forget(names) }
        }
        if (ClipStore.stored()) names.forEach { File(ClipStore.sessionsDir, it).delete() }
    }

    /** A session with nothing in it, dropped and not come back for as long as a session waits: it is over. */
    private fun endIfLongGone() {
        val cap = capture ?: return
        if (linkState.value != LinkState.CONNECTED && emptyState.value == cap.id && SystemClock.elapsedRealtime() - lastPcmAt > Sessions.BREAK_MS) endSession()
    }

    private fun endSession() {
        val cap = capture ?: return
        AppLog.i("session", "Session ${cap.id} ended after ${cap.posMs / 1000} s.")
        capture = null
        emptyState.value = null
        val lastAt = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - lastPcmAt)
        val job = scope.launch(Dispatchers.IO) {
            cap.finish()
            ClipStore.update(cap.id) { r ->
                r.copy(live = false, durationMs = cap.posMs, obs = cap.spans(), segments = cap.segments().filterNot { it.name in r.silence?.files.orEmpty() },
                    envelope = cap.envelope(), sessionGaps = cap.sessionGaps(), away = cap.away(), lastAt = lastAt)
            }
            val r = ClipStore.recordings.value.firstOrNull { it.file == cap.id }
            // nothing at all in it: it goes now
            if (ClipStore.loadedOk && r != null && Quiet.empty(r) && ClipStore.removeEmpty(r)) saidEmptyRemoved()
        }
        ending = job
    }

    fun saidEmptyRemoved() = toast(EMPTY_REMOVED)

    /** The loudness of the live session, for the trimmer, while it's still going. */
    fun liveEnvelope(file: String): List<Float>? = capture?.takeIf { it.id == file }?.envelope()

    /** The live session's loudness values [range] only (see [envelopeRange]), or null if [file] isn't the live session. */
    fun liveEnvelopePart(file: String, range: IntRange): List<Float>? = capture?.takeIf { it.id == file }?.envelope(range.first, range.last + 1)

    /** The live session's OBS stretches as they are now (the one still recording runs on), or null if [file] isn't it. */
    fun liveSpans(file: String): List<ObsSpan>? = capture?.takeIf { it.id == file }?.spansRunningOn()

    /** Whether a clip now would be sound only, and why ([dev.sharptalons.obsdirector.core.noVideo]). */
    val noVideoNow: kotlinx.coroutines.flow.Flow<NoVideo?>
        get() = kotlinx.coroutines.flow.combine(linkState, obsClosedState, statusSeenState, statusState) { link, closed, seen, s ->
            noVideo(link == LinkState.CONNECTED, closed, seen, s.recActive, s.recPaused)
        }.distinctUntilChanged()

    /** How long the live session [file] is so far, or null if it isn't the live one. */
    fun liveLengthMs(file: String): Long? = capture?.takeIf { it.id == file }?.posMs

    /** The live session, if there is one. */
    val sessionId: String? get() = capture?.id

    /** Session time of what you are hearing now (the newest sound, less what is queued to play). */
    fun heardSessionMs(): Long {
        val cap = capture ?: return 0
        // sound held back while a lost packet is asked for again is already on the session's clock
        return (cap.posMs + (engine?.repair?.heldMs() ?: 0) - (engine?.queuedMs() ?: 0)).coerceAtLeast(0)
    }

    /**
     * The saved audio of [r] covering [fromMs]..[toMs], as files and where each starts. For the
     * live session, the piece being written is finished first if it holds any of it, so a clip
     * can be played or shared moments after it is made.
     */
    suspend fun sessionAudio(r: Recording, fromMs: Long, toMs: Long): List<Pair<File, Long>> = withContext(dev.sharptalons.obsdirector.audio.PlayPath.dispatcher) {
        val cap = capture?.takeIf { it.id == r.file }
        if (cap != null) {
            cap.flush(toMs)
            ClipStore.audioFor(r, fromMs, toMs, cap.segments())
        } else ClipStore.audioFor(r, fromMs, toMs)
    }

    /**
     * Like [clipAudio], but only what is already saved, without finishing the piece being written: for
     * drawing the waveform. With [savedUntilMs], for the live session, how far its saved audio goes.
     */
    fun savedClipAudio(r: Recording, c: Clip, fromMs: Long, toMs: Long): List<Pair<File, Long>> {
        // where it is in the session is a guess: only its own copy is surely its sound
        if (c.fromOwn) ClipKeeper.fileOf(c)?.let { return listOf(it to c.ownFromMs) }
        if (c.obsCovers(fromMs, toMs)) {
            val f = File(dev.sharptalons.obsdirector.core.RepairManager.dir, c.repairedFile)
            if (f.exists()) return listOf(f to c.repairedFromMs)
        }
        val cap = capture?.takeIf { it.id == r.file }
        val live = if (cap != null) ClipStore.audioFor(r, fromMs, toMs, cap.segments()) else ClipStore.audioFor(r, fromMs, toMs)
        if (live.isNotEmpty()) return live
        return listOfNotNull(ClipKeeper.fileOf(c)?.let { it to c.ownFromMs })
    }

    /** The saved pieces of [r] that hold any of [fromMs]..[toMs], each with its file; like [savedClipAudio], it finishes nothing. */
    fun sessionPieces(r: Recording, fromMs: Long, toMs: Long): List<Pair<File, AudioSeg>> {
        val segments = capture?.takeIf { it.id == r.file }?.segments() ?: r.audioSegments()
        return ClipStore.audioFor(r, fromMs, toMs, segments).mapNotNull { (file, startMs) ->
            segments.firstOrNull { it.startMs == startMs && it.name == file.name }?.let { file to it }
        }
    }

    /** How far the live session [file]'s audio is saved, or null if it isn't the live one. */
    fun savedUntilMs(file: String): Long? = capture?.takeIf { it.id == file }?.savedUntilMs()

    /**
     * The sound of clip [c] for [fromMs]..[toMs]: its clean copy from OBS when it has one that
     * covers that stretch, the live copy otherwise (always there as the fallback).
     */
    suspend fun clipAudio(r: Recording, c: Clip, fromMs: Long, toMs: Long): List<Pair<File, Long>> {
        if (c.fromOwn) ClipKeeper.fileOf(c)?.let { return listOf(it to c.ownFromMs) }
        if (c.obsCovers(fromMs, toMs)) {
            val f = File(dev.sharptalons.obsdirector.core.RepairManager.dir, c.repairedFile)
            if (f.exists()) return listOf(f to c.repairedFromMs)
        }
        val live = sessionAudio(r, fromMs, toMs)
        if (live.isNotEmpty()) return live
        // the session audio is gone (cleared after the days chosen, or never finished): the clip's own copy
        val own = ClipKeeper.fileOf(c)
        if (own != null) return listOf(own to c.ownFromMs)
        return live
    }

    /** Plays [fromMs]..[toMs] of clip [c] (see [clipAudio]). */
    /**
     * Plays [fromMs]..[toMs] of a clip. Call on the main thread: the sound loads in the background,
     * then starts on the main thread, unless something newer was started or stopped meanwhile.
     */
    fun playClip(r: Recording, c: Clip, key: String, fromMs: Long, toMs: Long, atMs: Long = fromMs) {
        val player = dev.sharptalons.obsdirector.audio.ClipPlayer
        val ticket = player.reserve(key)
        // never behind a waveform: the files are found on the play path's own threads
        dev.sharptalons.obsdirector.audio.PlayPath.start({ player.timing.finding(player.now()); clipAudio(r, c, fromMs, toMs).also { player.timing.found(player.now()) } }) { pieces ->
                if (!player.isCurrent(ticket)) return@start
                when {
                    pieces.isEmpty() -> {
                        player.cancel(ticket)
                        AppLog.w("play", "No audio for clip '${c.note}' of ${r.file} (${fromMs / 1000}-${toMs / 1000} s). Segments on file: ${r.audioSegments().size}, audio deleted: ${r.audioSegments().isEmpty()}.")
                        toast("No audio saved for this part.")
                    }
                    !player.play(key, pieces, fromMs, toMs, atMs, ticket, c.cleanSkips().map { it.fromMs to it.toMs }) -> { player.cancel(ticket); toast("Couldn't play this audio.") }
                }
        }
    }

    // =============================================================== time

    /** The recording-file time of what you're hearing now (or what OBS is at, if not listening). */
    fun nowFileTimeMs(): Long {
        val heard = engine?.heardFileTimeMs() ?: -1
        if (heard > 0 && listenState.value) return heard
        val s = statusState.value
        if (!s.recActive) return 0
        val drift = if (s.recPaused) 0 else SystemClock.elapsedRealtime() - s.receivedAt
        return s.fileTimeMs + drift
    }

    // =============================================================== clips

    /**
     * Starts a clip, whether or not OBS is recording: clips are timed on the session (the phone's
     * own copy of the mix), so starting and stopping the recording never touches them, and
     * starting or ending a clip never touches the recording: nothing is written into it.
     */
    /** [fromMs]: where in the session the clip begins, when the finger went down before this call; else now. */
    fun startClip(fromMs: Long? = null) {
        val s = statusState.value
        if (runningClip.value != null || linkState.value != LinkState.CONNECTED || capture == null || obsClosedState.value) return
        // a note still waiting from the clip before is let go
        if (pendingNote.value != null) skipNote()
        // it starts at your tap; trim it afterwards to take in more (the sound around it is kept)
        runningClip.value = (fromMs ?: heardSessionMs()).coerceAtLeast(0)
        AppLog.i("clip", "Clip started at ${runningClip.value!! / 1000} s of ${capture?.id}.")
        val (name, number) = nextClip()
        runningName = name to number
        keepRunning(RunningClip(capture!!.id, runningClip.value!!, name, number))
        lastSaved.value = null
        vibrate(FeedbackTokens.CLIP_START)
    }

    /** The name and number the clip started now gets ("2026-11-28 19-02-11", 3). */
    fun nextClip(): Pair<String, Int> {
        val s = statusState.value
        val name = when {
            s.recActive && s.file.isNotBlank() -> s.file.substringBeforeLast('.')
            s.nextName.isNotBlank() -> s.nextName
            else -> java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss", java.util.Locale.US).format(java.util.Date())
        }
        // the name OBS would give changes every second: clips made before OBS records keep the first one
        val base = if (s.recActive) name else (idleName?.takeIf { it.second == capture?.id }?.first ?: name.also { idleName = it to capture?.id })
        val n = ClipStore.recordings.value.sumOf { r -> r.clips.count { it.name == base } }
        val max = ClipStore.recordings.value.flatMap { it.clips }.filter { it.name == base }.maxOfOrNull { it.number } ?: 0
        return base to maxOf(n, max) + 1
    }

    /** What the next clip will be called, for Monitor. */
    /** The next (or running) clip as the screen names it: "Clip 7". */
    fun nextClipName(): String = "Clip " + (runningName?.second ?: nextClip().second)

    private var runningName: Pair<String, Int>? = null
    /** the name and number of the running clip, or of one just cancelled that Undo can bring back */
    internal fun reservedClip(): Pair<String, Int>? = runningName?.takeIf { runningClip.value != null } ?: cancelled?.name
    /** the name OBS would have given, kept for the clips of this session made while OBS isn't recording */
    private var idleName: Pair<String, String?>? = null

    /** How long the running clip is so far. */
    fun runningClipMs(): Long = runningClip.value?.let { (heardSessionMs() - it).coerceAtLeast(0) } ?: 0

    fun endClip() = finishClip(auto = null)

    private val remindState = MutableStateFlow(0)
    /** Minutes a running clip has gone on, once the reminder has asked "Still clipping?" (0 while it hasn't). */
    val stillClipping: StateFlow<Int> get() = remindState
    /** "Keep going": the reminder goes until the next time it's due. */
    fun keepClipping() { remindState.value = 0 }

    /**
     * "Clip that": the last half minute (or as Settings say) saved at once as a finished clip, for a
     * moment already gone by. The session keeps the sound, so the clip can reach back before the tap.
     */
    fun clipLast() {
        if (runningClip.value != null || linkState.value != LinkState.CONNECTED || capture == null) return
        val now = heardSessionMs()
        if (now < 2000) return
        if (pendingNote.value != null) skipNote()
        runningClip.value = (now - Prefs.settings.value.clipLastSec * 1000L).coerceAtLeast(0)
        runningName = nextClip()
        lastSaved.value = null
        finishClip(auto = null)
    }

    /** Whether "Clip that" can act now: connected, no clip running, and some sound kept already. */
    fun canClipLast(): Boolean = runningClip.value == null && linkState.value == LinkState.CONNECTED && capture != null && heardSessionMs() >= 2000

    /** What Cancel threw away, for six seconds: Undo puts the clip back, still running from where it began. */
    private data class Cancelled(val startMs: Long, val name: Pair<String, Int>?, val kept: RunningClip?)
    private var cancelled: Cancelled? = null
    private val canUndo = MutableStateFlow(false)
    val cancelUndoable: StateFlow<Boolean> get() = canUndo
    private var undoJob: kotlinx.coroutines.Job? = null

    fun cancelClip() {
        val start = runningClip.value ?: return
        val kept = runningNoted
        cancelled = Cancelled(start, runningName, kept)
        runningClip.value = null
        keepRunning(null)
        lastSaved.value = "Clip cancelled. Nothing saved."
        canUndo.value = true
        undoJob?.cancel()
        undoJob = scope.launch { kotlinx.coroutines.delay(6000); canUndo.value = false; cancelled = null }
    }

    /** Undo for Cancel: the clip runs again from its first start, as if Cancel was never pressed. */
    fun undoCancelClip() {
        val c = cancelled ?: return
        undoJob?.cancel()
        cancelled = null
        canUndo.value = false
        if (runningClip.value != null) return
        runningClip.value = c.startMs
        runningName = c.name
        keepRunning(c.kept)
        lastSaved.value = null
    }

    private fun endClipIfRunning(why: String) {
        if (runningClip.value != null) finishClip(auto = why)
    }

    private fun finishClip(auto: String?) {
        val start = runningClip.value ?: return
        AppLog.i("clip", "Clip ended${if (auto != null) " by itself ($auto)" else ""}; it began at ${start / 1000} s.")
        val cap = capture ?: run { runningClip.value = null; return }
        val file = cap.id
        val end = maxOf(start + 1000, heardSessionMs())
        runningClip.value = null
        val (name, number) = runningName ?: nextClip()
        runningName = null
        val clip = Clip(ClipStore.newId(), start, end, name = name, number = number, pc = pcState.value?.name ?: Prefs.settings.value.lastPcName)
        saveSession()
        ClipStore.addClip(file, clip)
        keepRunning(null)
        // close the audio piece being written, so the new clip can be played straight away
        scope.launch(Dispatchers.IO) { cap.flush(end); saveSession() }
        vibrate(FeedbackTokens.CLIP_SAVED)
        val why = when (auto) {
            "net" -> ", ended when the connection dropped"
            "disconnect" -> ", ended when you disconnected"
            "closed" -> ", ended when the app closed"
            else -> ""
        }
        lastSaved.value = "${clip.shortName()} saved, ${len(end - start)} long$why"
        // the note stays open however long someone takes over it, and is saved on the clip whenever it comes
        pendingNote.value = if (Prefs.settings.value.askNote && auto == null) file to clip else null
    }

    fun saveNote(note: String, tags: List<String>) {
        val (file, clip) = pendingNote.value ?: return
        pendingNote.value = null
        // only the note and tags go onto the clip as it is now: a star, a trim, cuts or a suggestion made meanwhile stay
        val now = ClipStore.recordings.value.firstOrNull { it.file == file }?.clips?.firstOrNull { it.id == clip.id }
        if (now == null) {
            // deleted while the note was open: nothing comes back to life
            toast(clip.shortName() + " was deleted, so its note wasn't saved.")
            return
        }
        val c = now.copy(note = note.trim(), tags = tags)
        ClipStore.updateClip(file, c)
        lastSaved.value = c.shortName() + " saved"
    }

    fun skipNote() {
        pendingNote.value = null
    }

    // =============================================================== OBS recordings and their AACs

    /**
     * The OBS recordings the phone was connected for, newest first, from the sessions' OBS spans
     * (and entries from before 0.9.0, which were one recording each).
     */
    /** [removedToo]: also those taken off the list here, which still join their neighbours into one session. */
    fun obsRecordings(recs: List<Recording>, s: Status, removedToo: Boolean = false): List<ObsRecording> {
        val found = LinkedHashMap<String, ObsRecording>()
        fun add(o: ObsRecording) {
            val had = found[o.file]
            found[o.file] = if (had == null) o else had.copy(startedAt = minOf(had.startedAt, o.startedAt), durationMs = maxOf(had.durationMs, o.durationMs),
                endedAt = maxOf(had.endedAt, o.endedAt))
        }
        for (r in recs) {
            if (!r.session) { add(ObsRecording(r.file, r.startedAt, r.durationMs, false)); continue }
            for (span in r.obs) add(ObsRecording(span.file, r.startedAt + span.fromMs - span.obsStartMs, span.obsStartMs + span.toMs - span.fromMs, false,
                endedAt = r.startedAt + span.toMs))
        }
        if (s.recActive && s.file.isNotBlank()) add(ObsRecording(s.file, System.currentTimeMillis() - s.fileTimeMs, s.fileTimeMs, true))
        val hidden = Prefs.settings.value.hiddenObs
        return found.values.filter { removedToo || it.file !in hidden || (s.recActive && it.file == s.file) }
            .map { it.copy(live = s.recActive && it.file == s.file && linkState.value == LinkState.CONNECTED) }.sortedByDescending { it.startedAt }
    }

    /** Saving an OBS recording as AAC: converting on the PC, then copying to the phone. */
    data class AacJob(val stage: String, val percent: Int)

    private val aacState = MutableStateFlow<Map<String, AacJob>>(emptyMap())
    val aacJobs: StateFlow<Map<String, AacJob>> get() = aacState
    private val aacFailedState = MutableStateFlow<Map<String, String>>(emptyMap())
    /** file -> the error a save ended with, until it is tried again (for the Queue page) */
    val aacFailed: StateFlow<Map<String, String>> get() = aacFailedState
    private val aacCopies = HashMap<String, kotlinx.coroutines.Job>()
    private fun setAac(file: String, job: AacJob?) { aacState.value = if (job == null) aacState.value - file else aacState.value + (file to job) }

    /** Where an OBS recording's AAC is kept on the phone. */
    fun aacFile(file: String): File = File(File(app.filesDir, "aac").apply { mkdirs() }, file.substringBeforeLast('.') + ".m4a")

    /** Asks the PC to turn a finished recording's sound into AAC (with OBS's own FFmpeg), then copies it here. */
    fun saveAac(file: String) {
        if (aacState.value[file] != null) return
        aacFailedState.value = aacFailedState.value - file
        setAac(file, AacJob("converting", 0))
        scope.launch {
            val r = connection?.command("recording.aac", mapOf("file" to JsonPrimitive(file)))
            if (r == null || !r.ok()) return@launch failAac(file, r?.get("error")?.jsonPrimitive?.content ?: "not_connected")
            val d = r.data()
            if (d?.get("state")?.jsonPrimitive?.content == "ready") downloadAac(file, d)
        }
    }

    fun cancelAac(file: String) {
        val job = aacState.value[file] ?: return
        aacCopies.remove(file)?.cancel()
        if (job.stage == "converting") scope.launch { connection?.command("recording.aac.cancel", mapOf("file" to JsonPrimitive(file))) }
        setAac(file, null)
    }

    fun deleteAac(file: String) { aacFile(file).delete(); SyncManager.forget(file) }

    /**
     * Takes an OBS recording off this phone's Recordings list: stops any sync, deletes its sound
     * from the phone if it came, and hides it. The recording on the PC, and the clips made during
     * it, aren't touched. [restore] puts it back (Undo).
     */
    fun removeObs(file: String) {
        if (aacState.value[file] != null) cancelAac(file)
        SyncManager.want(file, false)
        deleteAac(file)
        Prefs.update { it.copy(hiddenObs = it.hiddenObs + file) }
    }

    fun restoreObs(file: String) = Prefs.update { it.copy(hiddenObs = it.hiddenObs - file) }

    /** When the live mix last lost packets (elapsed ms): syncing stops for a while after one. */
    @Volatile var lastDropoutAt = 0L

    /** What a command answers when the PC said nothing. */
    val NO_ANSWER = setOf("timeout", "disconnected", "not_connected")

    /** Connects to the PC used last, as Monitor's key does; nothing while a connection is up or being tried. */
    fun connectLast() {
        val s = Prefs.settings.value
        val idle = linkState.value == LinkState.DISCONNECTED || linkState.value == LinkState.LOST && !s.autoReconnect
        if (idle && s.lastIp.isNotBlank()) connect(FoundPc(s.lastPcName.ifBlank { "PC at ${s.lastIp}" }, s.lastIp, s.lastPort, lastSeen = 0))
    }

    /** A command to the PC, or null when not connected. For SyncManager. */
    suspend fun rpc(cmd: String, args: Map<String, kotlinx.serialization.json.JsonElement>): JsonObject? =
        if (linkState.value == LinkState.CONNECTED) connection?.command(cmd, args) else null

    private fun failAac(file: String, error: String) {
        setAac(file, null)
        if (error == "cancelled") return
        aacFailedState.value = aacFailedState.value + (file to error)
        toast(when (error) {
            "still_recording" -> "OBS is still making that recording. Save it once it stops."
            "aac_unavailable" -> "The PC can't make AAC files: OBS's FFmpeg isn't the version the plugin expects. Update OBS and the plugin."
            "unknown_recording" -> "The PC can't find that recording. It may have been moved or renamed, or the OBS Director plugin on the PC needs updating."
            "recording_missing" -> "That recording isn't on the PC any more."
            "no_audio" -> "That recording has no sound to save."
            "busy" -> "The PC is making another AAC file. Try again once it's done."
            "unknown_command" -> "Update the OBS Director plugin on the PC to save AAC files."
            "not_connected", "timeout" -> "Not connected to the PC."
            else -> "The PC couldn't make the AAC file ($error)."
        })
    }

    /**
     * Pictures from OBS recording [file] at [fileTimes] (ms), [width] pixels wide, as JPEGs in
     * [dir]: the PC makes each one from the recording (recording.frames, then GET /frame/<token>).
     * Answers the files it got, in order, and an error code when it got none.
     */
    suspend fun fetchFrames(file: String, fileTimes: List<Long>, width: Int, dir: File): Pair<List<File>, String?> {
        val ip = pcState.value?.ip ?: return emptyList<File>() to "not_connected"
        val res = rpc("recording.frames", mapOf("file" to JsonPrimitive(file), "width" to JsonPrimitive(width),
            "times" to kotlinx.serialization.json.JsonArray(fileTimes.map { JsonPrimitive(it) }))) ?: return emptyList<File>() to "not_connected"
        if (!res.ok()) return emptyList<File>() to (res["error"]?.jsonPrimitive?.content ?: "failed")
        val d = runCatching { res["data"]!!.jsonObject }.getOrNull() ?: return emptyList<File>() to "bad_reply"
        val port = d["port"]?.jsonPrimitive?.content?.toIntOrNull() ?: 4470
        val frames = runCatching { d["frames"]!!.jsonArray.map { it.jsonObject } }.getOrDefault(emptyList())
        dir.mkdirs()
        val got = withContext(Dispatchers.IO) {
            frames.mapNotNull { f ->
                val token = f["token"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val at = f["at"]?.jsonPrimitive?.content ?: "0"
                val out = File(dir, "${file.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9_-]"), "_")}-$at.jpg")
                if (httpGet(ip, port, "/frame/$token", out)) out else null
            }
        }
        return got to (if (got.isEmpty()) "no_frames" else null)
    }

    /** A plain GET from the PC's web port into [out]; true when it came whole. */
    private fun httpGet(ip: String, port: Int, path: String, out: File): Boolean = runCatching {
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
            var length = -1L
            while (true) {
                val h = line()
                if (h.isEmpty()) break
                if (h.lowercase().startsWith("content-length:")) length = h.substringAfter(':').trim().toLongOrNull() ?: -1
            }
            val n = part.outputStream().use { input.copyTo(it) }
            check(n > 0 && (length < 0 || n == length)) { "incomplete" }
        }
        check(part.renameTo(out))
    }.onFailure { File(out.path + ".part").delete() }.isSuccess

    /** Copies the finished AAC from the PC's web port, a piece at a time, with progress. */
    private fun downloadAac(file: String, d: JsonObject) {
        val token = d["token"]?.jsonPrimitive?.content ?: return failAac(file, "bad_reply")
        val port = d["port"]?.jsonPrimitive?.content?.toIntOrNull() ?: 4470
        val ip = pcState.value?.ip ?: return failAac(file, "not_connected")
        setAac(file, AacJob("copying", 0))
        aacCopies[file] = scope.launch(Dispatchers.IO) {
            val out = aacFile(file)
            val part = File(out.path + ".part")
            val ok = runCatching {
                java.net.Socket().use { sock ->
                    sock.connect(java.net.InetSocketAddress(ip, port), 5000)
                    sock.soTimeout = 20_000
                    sock.getOutputStream().apply {
                        write("GET /aac/$token HTTP/1.1\r\nHost: $ip:$port\r\nConnection: close\r\n\r\n".toByteArray())
                        flush()
                    }
                    val input = java.io.BufferedInputStream(sock.getInputStream(), 1 shl 16)
                    fun line(): String {
                        val sb = StringBuilder()
                        while (true) { val b = input.read(); if (b < 0 || b == '\n'.code) break; if (b != '\r'.code) sb.append(b.toChar()) }
                        return sb.toString()
                    }
                    check(line().split(' ').getOrNull(1) == "200") { "not found" }
                    var length = -1L
                    while (true) {
                        val h = line()
                        if (h.isEmpty()) break
                        if (h.lowercase().startsWith("content-length:")) length = h.substringAfter(':').trim().toLongOrNull() ?: -1
                    }
                    var got = 0L
                    var shown = -1
                    part.outputStream().use { o ->
                        val buf = ByteArray(1 shl 16)
                        while (isActive) {
                            val n = input.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            got += n
                            val pct = if (length > 0) (got * 100 / length).toInt() else 0
                            if (pct != shown) { shown = pct; setAac(file, AacJob("copying", pct)) }
                        }
                    }
                    check(isActive && (length < 0 || got == length)) { "incomplete" }
                }
                check(part.renameTo(out))
            }.isSuccess
            aacCopies.remove(file)
            if (!ok) part.delete()
            if (aacState.value[file]?.stage != "copying") return@launch // cancelled
            setAac(file, null)
            if (ok) toast("${file.substringBeforeLast('.')}.m4a saved on this phone") else toast("Copying the AAC file from the PC stopped. Try again.")
        }
    }

    // =============================================================== OBS control

    fun recordStart() = command("record.start")
    private var stoppingFile = ""
    private var stoppingLengthMs = 0L
    /** Stop, with a "Stopping…" state until OBS says it has, and a word if it hasn't after 10 s. */
    fun recordStop() {
        stopRequestedHere = true
        stoppingFile = statusState.value.file
        stoppingLengthMs = nowFileTimeMs()
        val at = SystemClock.elapsedRealtime()
        stoppingState.value = at
        scope.launch {
            val r = connection?.command("record.stop", emptyMap())
            if (r == null || !r.ok()) {
                stoppingState.value = 0
                stopRequestedHere = false
                toast(errorWords(r?.get("error")?.jsonPrimitive?.content))
                return@launch
            }
            kotlinx.coroutines.delay(10_000)
            if (stoppingState.value == at && statusState.value.recActive) {
                stoppingState.value = 0
                toast("OBS hasn't stopped the recording yet. Check OBS on ${pcState.value?.name ?: "the PC"}.")
            }
        }
    }
    fun recordPause(pause: Boolean) = command(if (pause) "record.pause" else "record.resume")
    fun streamStop() = command("stream.stop")

    private fun command(cmd: String, args: Map<String, JsonPrimitive> = emptyMap()) {
        scope.launch {
            val r = connection?.command(cmd, args) ?: return@launch
            if (!r.ok()) toast(errorWords(r["error"]?.jsonPrimitive?.content))
        }
    }

    /** What went wrong, in words, with what to do about it. */
    fun errorWords(code: String?): String {
        val pcName = pcState.value?.name
        return when (code) {
            "not_connected" -> "Not connected to ${pcName ?: "the OBS PC"}. Wait for it to reconnect, then try again."
            "timeout" -> "${pcName ?: "The OBS PC"} didn't answer in time. Try again in a moment."
            "unknown_recording" -> "The PC can't find that recording. It may have been moved or renamed."
            "recording_missing" -> "That recording is no longer on the PC."
            "still_recording" -> "That recording is still running. Stop it first."
            "not_controller" -> "Another device controls the recording. At the desk, choose this phone under Tools, OBS Director to use it here."
            "busy" -> "OBS is busy with another one. Try again when it has finished."
            "aac_unavailable" -> "Save as AAC can't run with this version of OBS."
            else -> "OBS couldn't do that just now. Try again in a moment."
        }
    }

    // =============================================================== desk

    fun sendDesk(text: String) {
        val t = text.trim().take(1000)
        if (t.isEmpty()) return
        val m = DeskMessage(java.util.UUID.randomUUID().toString(), false, t, from = Prefs.settings.value.deviceName, mine = true, state = "sending")
        deskState.value = deskState.value + m
        postDesk(m)
    }

    /** Send again a message that didn't go. */
    fun retryDesk(id: String) {
        val m = deskState.value.firstOrNull { it.id == id && it.state == "failed" } ?: return
        deskState.value = deskState.value.map { if (it.id == id) it.copy(state = "sending") else it }
        postDesk(m)
    }

    private fun postDesk(m: DeskMessage) {
        scope.launch {
            val r = connection?.command("desk.send", mapOf("id" to JsonPrimitive(m.id), "text" to JsonPrimitive(m.text)))
            val ok = r?.ok() == true
            deskState.value = deskState.value.map {
                if (it.id != m.id) it
                else if (ok) it.copy(state = if (it.state == "seen") "seen" else "sent") else it.copy(state = "failed")
            }
        }
    }

    private fun chatMessage(o: JsonObject): DeskMessage? {
        val id = o["id"]?.jsonPrimitive?.content ?: return null
        val text = o["text"]?.jsonPrimitive?.content ?: return null
        val prim = { k: String -> o[k]?.jsonPrimitive?.content }
        val seen = prim("seen") == "true"
        val seenBy = (o["seenBy"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { v ->
            val s = v as? JsonObject ?: return@mapNotNull null
            DeskSeer(s["name"]?.jsonPrimitive?.content ?: return@mapNotNull null, s["desk"]?.jsonPrimitive?.content == "true",
                s["at"]?.jsonPrimitive?.content?.toDoubleOrNull()?.toLong() ?: 0L)
        } ?: emptyList()
        return DeskMessage(
            id = id, fromDesk = prim("desk") == "true", text = text,
            at = prim("at")?.toDoubleOrNull()?.toLong() ?: System.currentTimeMillis(),
            from = prim("from") ?: "", mine = prim("mine") == "true", state = if (seen) "seen" else "sent", seenBy = seenBy,
        )
    }

    /** After connecting: the chat so far, from OBS, plus anything of ours that didn't go. */
    private suspend fun loadDeskHistory() {
        val r = connection?.command("desk.history") ?: return
        if (!r.ok()) return
        val msgs = (r.data()?.get("messages") as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.let(::chatMessage) } ?: return
        val ids = msgs.map { it.id }.toSet()
        val pending = deskState.value.filter { it.mine && it.state != "sent" && it.state != "seen" && it.id !in ids }
        // this phone's own alert cards and notes stay, in time order
        val local = deskState.value.filter { it.kind != "message" }
        deskState.value = (msgs + pending + local).sortedBy { it.at }.takeLast(500)
        pending.filter { it.state == "failed" || it.state == "sending" }.forEach { postDesk(it) }
        reportedSeen.clear() // a new connection may be to a PC that restarted: say again what's on screen
        reportSeen()
    }

    private suspend fun deskFeed(text: String) {
        connection?.command("desk.feed", mapOf("text" to JsonPrimitive(text)))
    }

    // =============================================================== video

    fun setVideo(on: Boolean) {
        if (on == videoOn.value) return
        videoOn.value = on
        if (on) {
            scope.launch {
                val r = connection?.command("video.start") ?: return@launch
                videoToken = r.data()?.get("token")?.jsonPrimitive?.content
                if (videoToken == null) { videoOn.value = false; toast("The PC couldn't start the live output."); return@launch }
                startVideoClient()
            }
        } else stopVideo()
    }

    fun attachSurface(surface: Surface?) {
        videoSurface = surface
        if (surface == null) { videoClient?.stop(); videoClient = null }
        else if (videoOn.value && videoToken != null) startVideoClient()
    }

    @Synchronized
    private fun startVideoClient() {
        val surface = videoSurface ?: return
        val token = videoToken ?: return
        val host = connection?.peerHost ?: return
        videoClient?.stop()
        videoClient = VideoClient(host, Protocol.VIDEO_PORT, token, surface,
            onFrame = { videoFrames.value = videoFrames.value + 1 },
            onEnded = { if (videoOn.value) scope.launch { delay(1000); if (videoOn.value) startVideoClient() } }
        ).also { it.start() }
    }

    private fun stopVideo() {
        val wasOn = videoOn.value
        videoOn.value = false
        videoClient?.stop()
        videoClient = null
        videoToken = null
        if (wasOn) command("video.stop")
    }

    // =============================================================== alerts

    fun dismissAlert(id: String) = clearAlert(id)

    /** An alert: a notification, and a card in the Desk chat (on this phone only) with its actions. */
    private fun raise(a: Alert) {
        if (alertState.value.any { it.id == a.id }) return
        alertState.value = listOf(a) + alertState.value
        vibrate(if (a.severe) FeedbackTokens.ALERT_SEVERE else FeedbackTokens.ALERT)
        Notifier.alert(app, a)
        chatNote(DeskMessage("alert-${a.id}-${System.currentTimeMillis()}", false, a.body, from = a.title, kind = "alert",
            severe = a.severe, deskText = a.deskText, offerStart = a.offerStartRecording))
    }

    /** A line in this phone's chat that isn't a message: an alert card, or a connection note. */
    fun chatNote(m: DeskMessage) {
        deskState.value = (deskState.value + m).takeLast(500)
        // a connection note is shown, but doesn't count as unread
        if (!deskOpen && m.kind != "note") {
            deskUnread.value = deskUnread.value + 1
            if (m.kind == "alert") deskAlert.value = maxOf(deskAlert.value, if (m.severe) 2 else 1)
        }
    }

    private fun clearAlert(id: String) {
        if (alertState.value.none { it.id == id }) return
        alertState.value = alertState.value.filterNot { it.id == id }
        Notifier.cancelAlert(app, id)
    }

    private var batteryWarnedAt = -1

    private suspend fun alertLoop() {
        while (scope.isActive) {
            delay(1000)
            if (linkState.value != LinkState.CONNECTED) continue
            val s = statusState.value
            if (s.streamActive) {
                if (minuteStartDropped < 0) minuteStartDropped = s.dropped
                if (++minuteTicks >= 60) {
                    healthState.value = (healthState.value + (s.dropped - minuteStartDropped).coerceAtLeast(0)).takeLast(30)
                    minuteTicks = 0
                    minuteStartDropped = s.dropped
                }
            }
            val st = Prefs.settings.value
            val lv = levelsState.value
            val now = SystemClock.elapsedRealtime()

            // silent mix
            val silent = engine?.receivingAudio() == true && lv.leftDb < -55 && lv.rightDb < -55
            if (st.silenceSeconds > 0 && s.recActive && silent) {
                if (silentSince == 0L) silentSince = now
                if (now - silentSince >= st.silenceSeconds * 1000L)
                    raise(Alert("silence", false, "Mix silent for ${st.silenceSeconds} s.", "A mic may be muted, or the mix fader down.", deskText = "Mic is muted"))
            } else {
                if (silentSince != 0L && alertState.value.any { it.id == "silence" }) { clearAlert("silence"); toast("Sound is back in the mix") }
                silentSince = 0
            }

            // clipping
            if (st.alertClipping && lv.clipped && now - lastClipAlertAt > 60_000) {
                lastClipAlertAt = now
                raise(Alert("clip", false, "Mix clipping.", "Peaks are hitting 0 dB, so the recording will distort.", deskText = "Check mic levels, it's clipping"))
            }

            // disk space
            if (s.recActive && s.diskFreeMb >= 0) {
                val bytesPerSec = if (s.fileTimeMs > 10_000) s.recBytes * 1000.0 / s.fileTimeMs else 0.0
                if (bytesPerSec > 0) {
                    val hoursLeft = s.diskFreeMb * 1024.0 * 1024.0 / bytesPerSec / 3600.0
                    if (hoursLeft < st.diskHours) raise(Alert("disk", true, "Disk nearly full.",
                        "About ${"%.1f".format(hoursLeft)} h left on the OBS PC.", deskText = "Disk is nearly full"))
                }
            }

            // the phone's own battery: once each time it drops another 5% below the warning level
            val b = PhoneBattery.battery.value
            if (st.batteryWarn > 0 && !b.charging && b.percent in 1..st.batteryWarn) {
                if (batteryWarnedAt < 0 || b.percent <= batteryWarnedAt - 5) {
                    batteryWarnedAt = b.percent
                    clearAlert("battery")
                    raise(Alert("battery", b.percent <= 5, "Phone at ${b.percent}%.", "Plug it in: the session audio is still saving."))
                }
            } else if (b.charging || b.percent > st.batteryWarn) { batteryWarnedAt = -1; clearAlert("battery") }

            // dropped frames in the last minute
            if (s.streamActive && dropHistory.size > 2) {
                val minuteAgo = synchronized(dropHistory) { dropHistory.firstOrNull { it.first >= now - 60_000 } ?: dropHistory.first() }
                val dropped = s.dropped - minuteAgo.second
                if (dropped > st.dropsPerMinute) raise(Alert("drops", false, "The stream is dropping frames",
                    "$dropped in the last minute. Usually the venue's upload, not OBS.", deskText = "Stream is dropping frames"))
                else if (dropped == 0) clearAlert("drops")
            }
        }
    }

    fun deskAboutAlert(a: Alert) {
        a.deskText?.let { sendDesk(it) }
        toast("Sent to the desk")
    }

    // =============================================================== helpers

    /**
     * Vibrates at the strength chosen in Settings (off, light, medium, strong). Patterns are
     * off/on pairs; phones that can't vary the strength get shorter buzzes for light.
     */
    fun vibrate(pattern: LongArray) {
        if (!::app.isInitialized) return
        val level = Prefs.settings.value.haptics.coerceIn(0, 3)
        if (level == 0) return
        val v = ContextCompat.getSystemService(app, Vibrator::class.java) ?: return
        // stronger settings buzz both harder (where the phone can) and longer
        val scale = FeedbackTokens.BUZZ_LENGTH_SCALE[level - 1]
        val timing = LongArray(pattern.size) { i -> if (i % 2 == 1) (pattern[i] * scale).toLong().coerceAtLeast(10) else pattern[i] }
        runCatching {
            if (v.hasAmplitudeControl()) {
                val strength = FeedbackTokens.BUZZ_AMPLITUDE[level - 1]
                v.vibrate(VibrationEffect.createWaveform(timing, IntArray(pattern.size) { i -> if (i % 2 == 1) strength else 0 }, -1))
            } else {
                v.vibrate(VibrationEffect.createWaveform(timing, -1))
            }
        }
    }

    fun serviceIntent(): Intent = Intent(app, MonitorService::class.java)

    fun tc(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return "%02d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60)
    }

    fun len(ms: Long): String {
        val s = (ms + 500) / 1000
        return if (s < 60) "$s s" else "${s / 60} m ${"%02d".format(s % 60)} s"
    }
}
