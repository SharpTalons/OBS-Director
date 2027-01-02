package dev.sharptalons.obsdirector.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.core.content.edit
import dev.sharptalons.obsdirector.ui.ROOM_KEPT
import dev.sharptalons.obsdirector.ui.clipTitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What the Queue page shows, from what the app already knows: nothing here does any of the work or is the truth about it,
 * and nothing is polled. Off the main thread. While the page or Recordings is in front, it is worked out when something
 * changes, at most four times a second; else only when some task begins, ends or fails (so that what is done is kept and a
 * passing failure is tried again), never at each percent. What is decided is in [WorkBrain] and [WorkKeys].
 */
@android.annotation.SuppressLint("StaticFieldLeak") // holds only the application context
object Work {
    data class View(val tasks: List<Task> = emptyList(), val freeBytes: Long = 0, val keptBytes: Long = ROOM_KEPT)

    private val viewState = MutableStateFlow(View())
    val view: StateFlow<View> get() = viewState

    /** For the chip: the number the top line begins with, and whether it is of those that need the person. */
    val counts: Flow<Pair<Int, Boolean>> = viewState.map { v -> countsOf(v.tasks) }.distinctUntilChanged()
    fun countsOf(tasks: List<Task>): Pair<Int, Boolean> {
        val need = tasks.count { it.state == WorkState.NEEDS_YOU }
        return if (need > 0) need to true else tasks.count { it.state == WorkState.WORKING || it.state == WorkState.WAITING } to false
    }

    /** for tests and pictures */
    internal fun show(view: View) { viewState.value = view }
    /** for the check that nothing works unseen, or on the main thread: how many looks, and on which thread the last was */
    @Volatile internal var looks = 0
    @Volatile internal var lookedOn: Thread? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private lateinit var app: Context
    private var brain: WorkBrain? = null
    private var factsOf: List<Recording>? = null
    private var facts = mapOf<String, ClipFact>()
    /** 0 none, 1 metered, 2 not metered */
    private val net = MutableStateFlow(0)
    private val asked = MutableStateFlow(0)

    /** [raw] while someone is looking, else [quiet]. */
    @OptIn(ExperimentalCoroutinesApi::class)
    internal fun <T> woken(looked: Flow<Boolean>, raw: Flow<T>, quiet: Flow<T>): Flow<T> =
        looked.distinctUntilChanged().flatMapLatest { if (it) raw else quiet }

    private class Kept(private val app: Context) : WorkBrain.Store {
        private val file = File(app.filesDir, "work.json")
        private val speeds by lazy { app.getSharedPreferences("work", Context.MODE_PRIVATE) }
        override fun read(): String? = file.takeIf { it.exists() }?.readText()
        // at once, on this background thread: a retry is noted before it is made, whatever happens next
        override fun write(text: String) { SafeWrite.text(file, text) }
        override fun speeds(kind: String) = speeds.getString(kind, "").orEmpty()
        override fun keepSpeeds(kind: String, text: String) = speeds.edit { putString(kind, text) }
    }

    fun start(context: Context): kotlinx.coroutines.Job {
        app = context.applicationContext
        return scope.launch {
            brain = WorkBrain(Kept(app))
            watchNet()
            val looked = viewState.subscriptionCount.map { it > 0 }
            woken(looked, changes(), marks()).conflate().collect {
                runCatching { look(viewState.subscriptionCount.value > 0) }.onFailure { AppLog.w("queue", "Couldn't work out the queue: ${it.message}") }
                delay(250)
            }
        }
    }

    private fun changes(): Flow<Any> = merge(
        merge<Any?>(Booth.jobs, Booth.app, Booth.listed, Director.link, Director.listening, Director.aacJobs, Director.aacFailed, Director.sendingLists,
            Director.failedLists, Director.status.map { it.recActive to it.file }.distinctUntilChanged()),
        merge<Any?>(PhoneVideos.coming, PhoneVideos.wanted, PhoneVideos.noRoom, PhoneVideos.failedSends, PhoneVideos.videos, SyncManager.syncs,
            SyncManager.paused, SessionSwap.states, Waveforms.progress, Waveforms.waiting),
        merge<Any?>(CaptionMaker.states, CaptionMaker.order, CaptionMaker.stopped, CaptionModel.british.now, CaptionModel.other.now, Busy.now,
            StudioExport.running, RescueRun.running, ClipStore.recordings, Prefs.settings.map { it.hiddenObs }.distinctUntilChanged()),
        merge<Any?>(Translator.now, Translator.stopped, CaptionStore.all, LanguageStore.all),
        merge<Any?>(ShareMake.jobs, net, asked),
    ).map { it ?: Unit }

    /** What begins, ends or fails: the same sources with how far they are left out. */
    private fun marks(): Flow<Any> = merge(
        merge<Any?>(Booth.jobs.map { l -> l.map { it.id to it.state } }.distinctUntilChanged(), Booth.listed, Director.link,
            Director.aacJobs.map { it.keys }.distinctUntilChanged(), Director.aacFailed),
        merge<Any?>(PhoneVideos.coming.map { it.keys }.distinctUntilChanged(), PhoneVideos.failedSends,
            SyncManager.syncs.map { m -> m.values.map { it.file to it.state } }.distinctUntilChanged(),
            SessionSwap.states.map { m -> m.mapValues { it.value.javaClass } }.distinctUntilChanged(),
            Waveforms.progress.map { it?.done }.distinctUntilChanged()),
        merge<Any?>(CaptionMaker.states.map { m -> m.mapValues { it.value.javaClass } }.distinctUntilChanged(),
            CaptionModel.british.now.map { Triple(it.ready, it.percent != null, it.why) }.distinctUntilChanged(),
            CaptionModel.other.now.map { Triple(it.ready, it.percent != null, it.why) }.distinctUntilChanged()),
        merge<Any?>(Translator.now.map { m -> m.mapValues { it.value.working to it.value.why } }.distinctUntilChanged(), Translator.stopped,
            LanguageStore.all.map { m -> m.mapValues { Triple(it.value.ready, it.value.coming, it.value.why) } }.distinctUntilChanged()),
        merge<Any?>(ShareMake.jobs.map { l -> l.map { it.id to it.working } }.distinctUntilChanged(), net, asked),
    ).map { it ?: Unit }

    private fun watchNet() {
        runCatching {
            app.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) {
                    net.value = if (!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) 0
                        else if (c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) 2 else 1
                }
                override fun onLost(network: Network) { net.value = 0 }
            })
        }
    }

    private fun sessionName(at: Long) = SimpleDateFormat("EEEE d MMMM · HH:mm", Locale.getDefault()).format(Date(at))

    private fun snapshot(brain: WorkBrain): WorkInput {
        val recs = ClipStore.recordings.value
        if (recs !== factsOf) {
            facts = recs.flatMap { r ->
                r.clips.map { c ->
                    val home = r.homeFile(c)
                    c.id to ClipFact(c.label.ifBlank { clipTitle(r, c) }, sessionName(r.startedAt), r.startedAt, home ?: r.file, c.keptMs / 1000.0,
                        home?.let { r.partIn(it, c)?.startMs } ?: c.startMs, r.file)
                }
            }.toMap()
            factsOf = recs
        }
        val sessions = HashMap<String, Pair<String, Long>>()
        for (r in recs) {
            sessions[r.file] = sessionName(r.startedAt) to r.startedAt
            for (s in r.obs) sessions.getOrPut(s.file) { sessionName(r.startedAt) to r.startedAt }
        }
        for (t in SyncManager.times.value) sessions.getOrPut(t.file) { sessionName(t.startedAt) to t.startedAt }
        val status = Director.status.value
        val aac = Director.aacJobs.value
        val states = CaptionMaker.states.value
        return WorkInput(
            now = System.currentTimeMillis(), connected = Director.link.value == LinkState.CONNECTED && Booth.listed.value, jobs = Booth.jobs.value,
            app = Booth.app.value, coming = PhoneVideos.coming.value, wanted = PhoneVideos.wanted.value, noRoom = PhoneVideos.noRoom.value,
            sendFailed = PhoneVideos.failedSends.value, saved = PhoneVideos.videos.value.mapValues { it.value.savedAt },
            syncs = SyncManager.syncs.value, syncPaused = SyncManager.paused.value, aac = aac, aacFailed = Director.aacFailed.value,
            // (the disk is asked only about a save that has just gone)
            aacHere = brain.saving().filter { it !in aac && Director.aacFile(it).exists() }.toSet(),
            hiddenObs = Prefs.settings.value.hiddenObs, recording = status.file.takeIf { status.recActive },
            swaps = SessionSwap.states.value, drawing = Waveforms.progress.value, drawWaits = Waveforms.waiting.value,
            captions = states, captionOrder = CaptionMaker.order.value, captionStopped = CaptionMaker.stopped.value,
            noSpeechAt = states.filterValues { it == CaptionState.NoSpeech }.keys.associateWith { CaptionStore.of(it)?.madeAt ?: 0 },
            downloads = listOf(CaptionModel.british to "Captions model", CaptionModel.other to "Captions model, other languages")
                .map { (p, name) -> Download(if (p === CaptionModel.british) "british" else "other", name, p.now.value, p.bytes) } +
                languageDownloads(),
            translations = translations(facts.keys),
            busy = Busy.now.value, shares = ShareMake.jobs.value, exporting = StudioExport.running.value.isNotEmpty(), checking = RescueRun.running.value,
            sending = Director.sendingLists.value, failedLists = Director.failedLists.value.mapValues { it.value.words },
            clips = facts, sessions = sessions, deleted = ClipStore.deleted.clips.toSet(), monitoring = Director.listening.value)
    }

    private const val LANGUAGE = "lang-"

    /** Every language's download, and those that are here. */
    internal fun languageDownloads(): List<Download> = LanguageStore.all.value.map { (direction, d) ->
        Download("$LANGUAGE$direction", Languages.name(direction.removePrefix("en-").removeSuffix("-en")), modelState(direction, d),
            LanguageStore.bytes(direction), language = true)
    }

    /** A language's download as the captions' own are said. */
    private fun modelState(direction: String, d: LanguageStore.Direction) = CaptionModel.State(d.ready,
        if (d.coming) (d.got * 100 / LanguageStore.bytes(direction).coerceAtLeast(1)).toInt().coerceIn(0, 100) else null, d.why, d.mobile, d.damaged)

    /** The second languages of the clips that are here. */
    internal fun translations(clips: Set<String>): List<Translation> = CaptionStore.all.value.values.filter { it.clip in clips && it.tracks.isNotEmpty() }.flatMap { c ->
        c.tracks.mapNotNull { track ->
            val directions = Languages.directions(c.language, track.lang) ?: return@mapNotNull null
            val status = Translator.now.value[c.clip to track.lang]
            val pending = CaptionTracks.pending(c, track.lang).isNotEmpty()
            val stopped = Translator.isStopped(c.clip, track.lang)
            val missing = directions.filterNot(LanguageStore::ready).map { modelState(it, LanguageStore.state(it)) }
            val hold = if (pending && !stopped && missing.isEmpty() && status?.working != true) CaptionMaker.translationHold(c.clip, track.lang) else null
            Translation(c.clip, track.lang, Languages.name(track.lang), pending, stopped, status?.working == true, status?.percent,
                status?.why, hold?.why, hold?.canForce == true, missing, TranslateNative.cantRun.value)
        }
    }

    private fun look(looked: Boolean) {
        val brain = brain ?: return
        looks++
        lookedOn = Thread.currentThread()
        val i = snapshot(brain)
        val out = brain.look(i, net.value > 0, net.value == 2, looked) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(it)) }
        if (out.again.isNotEmpty()) scope.launch(Dispatchers.Main) { out.again.forEach(keys::again) }
        val short = looked && (i.noRoom.isNotEmpty() || i.swaps.values.any { it is SessionSwap.State.NoRoom })
        viewState.value = View(out.tasks, if (short) PhoneStorage.read(app).freeBytes else 0)
    }

    // ------------------------------------------------------------- what the person asks

    private val keys = WorkKeys(Phone)

    /** [job] with the brain, off the main thread, and the page looked at again. */
    private fun note(job: (WorkBrain) -> Unit) {
        scope.launch { brain?.let(job); asked.value++ }
    }

    fun again(t: Task) { note { it.pressedAgain(t.id) }; keys.again(t) }
    fun cancel(t: Task) { note { it.cancelled(t.id) }; keys.cancel(t) }
    fun generateNow(t: Task) = keys.generateNow(t)
    fun doNext(t: Task) = keys.doNext(t)
    fun clearDone() = note { it.clearDone() }

    fun dismiss(tasks: List<Task>) = note { brain ->
        val undo = brain.dismiss(tasks)
        Director.toast(if (tasks.size == 1) "Dismissed" else "${tasks.size} dismissed", action = "Undo" to { note { undo() } })
    }

    /** The PC's order, as a finger changes it. */
    val order = Reorder(CoroutineScope(SupervisorJob() + Dispatchers.Default), { QueueOrder.waiting(Booth.jobs.value) }, Booth::setOrder) { words, undo ->
        Director.toast(words, action = undo?.let { "Undo" to it })
    }

    private object Phone : WorkApp {
        private fun pack(key: String) = if (key == "other") CaptionModel.other else CaptionModel.british

        override fun extract(file: String, clipId: String) {
            val r = ClipStore.recordings.value.firstOrNull { r -> r.clips.any { it.id == clipId } } ?: return
            val inFile = r.partIn(file, r.clips.first { it.id == clipId }) ?: return
            Booth.requestVideo(file, clipId, inFile, personal = Booth.lists.value[file]?.firstOrNull { it.id == clipId }?.state != "official")
        }
        override fun sendFailed(key: String) = key in PhoneVideos.failedSends.value
        override fun sendNeedsRoom(key: String) = key in PhoneVideos.noRoom.value
        override fun sendAgain(key: String) = PhoneVideos.sendAgain(key)
        override fun lookForRoom() = PhoneVideos.retry()
        override fun fetch(file: String, clipId: String, name: String): Boolean {
            val job = Booth.jobs.value.filter { it.file == file && it.clipId == clipId && it.done && it.kind.isEmpty() }.maxByOrNull { it.created } ?: return false
            PhoneVideos.get(file, clipId, job, "720", name, ((facts[clipId]?.seconds ?: 0.0) * 1000).toLong())
            return true
        }
        override fun stopSend(key: String) = PhoneVideos.stopComing(key)
        override fun syncAgain(file: String) = SyncManager.retry(file)
        override fun syncStop(file: String) = SyncManager.want(file, false)
        override fun save(file: String) = Director.saveAac(file)
        override fun saveStop(file: String) = Director.cancelAac(file)
        override fun lineUp(file: String) = SessionSwap.retry(file)
        override fun captionsAgain(clipId: String) {
            CaptionStore.change(clipId) { it?.takeIf(CaptionEdits::writingAgain)?.let(CaptionEdits::takeBack) }
            CaptionMaker.again(clipId)
        }
        override fun captionsNow(clipId: String) = CaptionMaker.force(clipId)
        override fun captionsNext(clipId: String) = CaptionMaker.first(clipId)
        override fun captionsStop(clipId: String) = CaptionMaker.cancel(clipId)
        override fun translateAgain(clipId: String, lang: String) {
            val c = CaptionStore.of(clipId) ?: return
            Languages.directions(c.language, lang)?.filterNot(LanguageStore::ready)?.let { if (it.isNotEmpty()) LanguageStore.download(it) }
            Translator.ask(clipId, lang)
        }
        override fun translateNow(clipId: String, lang: String) = Translator.force(clipId, lang)
        override fun translateStop(clipId: String, lang: String) = Translator.cancel(clipId, lang)
        override fun download(pack: String) =
            if (pack.startsWith(LANGUAGE)) LanguageStore.download(listOf(pack.removePrefix(LANGUAGE))) else pack(pack).download()
        override fun downloadStop(pack: String) =
            if (pack.startsWith(LANGUAGE)) LanguageStore.cancel(listOf(pack.removePrefix(LANGUAGE))) else pack(pack).cancel()
        override fun sendList(file: String) = Director.sendClipList(file)
        override fun shareStop(id: String) = ShareMake.cancel(id)
        override fun say(words: String) = Director.toast(words)
    }
}
