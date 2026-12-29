package dev.sharptalons.obsdirector.core

import android.app.ActivityManager
import android.content.Context
import android.os.PowerManager
import android.os.Process
import androidx.core.content.edit
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.audio.PcmCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Writes captions, one clip at a time on a low-priority thread: the newest first, those asked for before them. Held back
 * while monitoring, exporting, saving battery, playing a clip, or short of battery; the model is in memory only while it
 * is used. What is done of a clip is kept after every piece.
 */
@android.annotation.SuppressLint("StaticFieldLeak")
object CaptionMaker {
    /** What the writing needs of the phone; a test on a computer gives its own. */
    internal interface Phone {
        /** filesDir/captions-work */
        val work: File
        /** nothing else wants the phone now */
        fun quiet(): Boolean
        fun roomInMemory(): Boolean
        suspend fun audio(r: Recording, clip: Clip, fromMs: Long, toMs: Long): List<Pair<File, Long>>
        fun decode(file: File, fromMs: Double, toMs: Double, go: () -> Boolean): ShortArray?
    }

    private var phone: Phone? = null

    private val stateMap = MutableStateFlow<Map<String, CaptionState>>(emptyMap())
    val states: StateFlow<Map<String, CaptionState>> get() = stateMap

    private val making = MutableStateFlow<Pair<String, Int>?>(null)
    private val failed = MutableStateFlow<Map<String, String>>(emptyMap())
    private val asked = MutableStateFlow<Set<String>>(emptySet())
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    // the application context, which lives as long as the app: not a leak
    @android.annotation.SuppressLint("StaticFieldLeak")
    private var app: Context? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var lowMemory = false
    /** not before this is a model loaded again: Android asked for memory, or loading didn't work */
    @Volatile private var memoryWait = 0L
    private const val NO_MEMORY = "Not enough free memory just now"

    private val thread = Executors.newSingleThreadExecutor { run ->
        Thread { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); run.run() }.apply { name = "captions" }
    }
    private val watcher by lazy { Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "captions-watch").apply { isDaemon = true } } }

    // the model in memory, one at a time: only the captions thread touches it
    private var engine = 0L
    private var engineModel = ""
    private var usedAt = 0L

    fun state(r: Recording, clip: Clip): CaptionState = stateOf(clip, CaptionStore.of(clip.id), CaptionSettings.on.value,
        CaptionSettings.onSince, CaptionNative.supported, CaptionModel.stateFor(CaptionSettings.language.value), clip.id in asked.value,
        making.value?.takeIf { it.first == clip.id }?.second, failed.value[clip.id], CaptionNative.cantRun.value)

    internal fun stateOf(clip: Clip, c: Captions?, on: Boolean, onSince: Long, supported: Boolean, model: CaptionModel.State,
                         asked: Boolean, making: Int?, failed: String?, cantRun: Boolean = false): CaptionState = when {
        making != null -> CaptionState.Making(making)
        c != null && (!asked || !supported) -> if (c.lines.isEmpty()) CaptionState.NoSpeech else CaptionState.Ready(c)
        !supported || !on && !asked -> CaptionState.Off
        // an older clip is only done when asked
        !asked && clip.createdAt < onSince -> CaptionState.Off
        cantRun -> CaptionState.Failed(CaptionNative.CANT_RUN)
        !model.ready -> CaptionState.NoModel(model.percent, model.why)
        failed != null -> CaptionState.Failed(failed)
        else -> CaptionState.Waiting
    }

    /** for tests: the phone to write on, and everything said so far forgotten */
    internal fun on(test: Phone?) {
        unload()
        phone = test
        memoryWait = 0
        lowMemory = false
        making.value = null
        failed.value = emptyMap()
        asked.value = emptySet()
    }

    internal fun failure(clipId: String): String? = failed.value[clipId]
    internal fun isAsked(clipId: String) = clipId in asked.value
    /** for tests: still waiting before a model is loaded again */
    internal val waitingForMemory: Boolean get() = System.nanoTime() < memoryWait

    /** Tried again, or made again: all but the lines the person changed. Also how an older clip is asked for. */
    fun again(clipId: String) {
        remember { it + clipId }
        failed.update { it - clipId }
        memoryWait = 0
        workFile(clipId)?.delete()
        look()
    }

    /** One at a time, so that what is stored is never older than what is held. */
    @Synchronized
    private fun remember(change: (Set<String>) -> Set<String>) {
        asked.update(change)
        app?.getSharedPreferences("captions", Context.MODE_PRIVATE)?.edit { putStringSet("asked", asked.value) }
    }

    /** Something changed: look for work now. */
    fun look() { wake.trySend(Unit) }

    /** Android wants memory: the model goes, now, and isn't loaded again for a minute. */
    fun trim() { lowMemory = true; memoryWait = System.nanoTime() + 60_000_000_000L; look() }

    fun start(context: Context) {
        val c = context.applicationContext
        app = c
        phone = OnPhone(c)
        asked.value = c.getSharedPreferences("captions", Context.MODE_PRIVATE).getStringSet("asked", emptySet()).orEmpty().toSet()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            combine(ClipStore.recordings, CaptionStore.all, CaptionSettings.on, combine(CaptionModel.british.now, CaptionModel.other.now) { _, _ -> },
                combine(making, failed, asked, CaptionSettings.language, CaptionNative.cantRun) { _, _, _, _, _ -> }) { recs, _, _, _, _ -> recs }
                .collect { recs ->
                    CaptionStore.follow(recs)
                    stateMap.value = recs.flatMap { r -> r.clips.map { it.id to state(r, it) } }.toMap()
                }
        }
        if (!CaptionNative.supported) return
        CoroutineScope(SupervisorJob() + thread.asCoroutineDispatcher()).launch {
            var pruned = false
            while (true) {
                withTimeoutOrNull(5_000) { wake.receive() }
                runCatching {
                    if (!pruned && ClipStore.loadedOk && CaptionStore.loaded) { prune(c); pruned = true }
                    if (pruned) pass()
                }.onFailure { AppLog.e("captions", "Writing captions failed.", it) }
                making.value = null
                // soon after use it goes, and at once when something else wants the phone
                if (engine != 0L && (!quiet() || System.nanoTime() - usedAt > 10_000_000_000L)) unload()
                lowMemory = false
            }
        }
    }

    private fun unload() {
        if (engine != 0L) CaptionNative.close(engine)
        engine = 0L
    }

    /** At start, when nothing waits for an Undo: what was deleted goes, with its captions. */
    private fun prune(c: Context) {
        val here = ClipStore.recordings.value.flatMapTo(HashSet()) { r -> r.clips.map { it.id } }
        CaptionStore.all.value.keys.filter { it !in here && it in ClipStore.deleted.clips }.forEach(CaptionStore::remove)
        File(c.filesDir, "captions-work").listFiles().orEmpty().filter { it.name.substringBefore('.') !in here }.forEach { it.delete() }
        remember { ids -> ids.filterTo(HashSet()) { it in here } }
    }

    private fun workFile(clipId: String): File? = phone?.let { File(it.work, clipId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json") }

    private class OnPhone(private val c: Context) : Phone {
        override val work = File(c.filesDir, "captions-work")

        override fun quiet(): Boolean {
            val battery = PhoneBattery.battery.value
            return !Director.listening.value && PhoneVideos.coming.value.isEmpty() && Busy.now.value.isEmpty() && !RescueRun.running.value &&
                c.getSystemService(PowerManager::class.java)?.isPowerSaveMode != true && !ClipPlayer.playback.value.sounding &&
                (battery.charging || battery.percent >= 15)
        }

        override fun roomInMemory(): Boolean {
            val m = ActivityManager.MemoryInfo()
            c.getSystemService(ActivityManager::class.java).getMemoryInfo(m)
            // the model and its work take about 1 GB
            return !m.lowMemory && m.availMem >= 1_000_000_000L
        }

        override suspend fun audio(r: Recording, clip: Clip, fromMs: Long, toMs: Long) = Director.clipAudio(r, clip, fromMs, toMs)

        override fun decode(file: File, fromMs: Double, toMs: Double, go: () -> Boolean) = PcmCodec.decode(file, fromMs, toMs, go)
    }

    private fun quiet(): Boolean = phone?.quiet() == true && !lowMemory

    private fun next(): Triple<Recording, Clip, CaptionNeed>? =
        ClipStore.recordings.value.also(CaptionStore::follow).asSequence().flatMap { r -> r.clips.asSequence().map { r to it } }
            .filter { (_, c) -> c.id !in failed.value }
            .mapNotNull { (r, c) ->
                CaptionListen.need(c, CaptionStore.of(c.id), CaptionSettings.on.value, CaptionSettings.onSince, c.id in asked.value)
                    ?.let { Triple(r, c, it) }
            }
            .sortedWith(compareByDescending<Triple<Recording, Clip, CaptionNeed>> { it.second.id in asked.value }
                .thenByDescending { it.second.createdAt })
            .firstOrNull()

    /** Writes what is waiting, until there is no more or something holds it back. On the captions thread. */
    internal fun pass() {
        val phone = phone ?: return
        // long enough after a load that didn't work: try again
        if (System.nanoTime() >= memoryWait) failed.update { f -> f.filterValues { it != NO_MEMORY } }
        while (!CaptionNative.cantRun.value && CaptionModel.stateFor(CaptionSettings.language.value).ready && quiet()) {
            val (r, clip, need) = next() ?: return
            val on = make(phone, r, clip, need)
            making.value = null
            if (!on) return
        }
    }

    private fun fail(clipId: String, why: String) {
        failed.update { it + (clipId to why) }
    }

    /** One clip. False: held back or stopped, so no more for now. */
    private fun make(phone: Phone, r: Recording, clip: Clip, need: CaptionNeed): Boolean {
        // first of all: nothing native can be asked before it, and without it nothing is tried
        if (!CaptionNative.load()) return false
        val had = CaptionStore.of(clip.id)
        val ranges = CaptionListen.ranges(clip, had, need)
        val language = CaptionSettings.language.value
        val file = workFile(clip.id) ?: return false
        val kept = runCatching { json.decodeFromString<CaptionWork>(file.readText()) }.getOrNull()
            ?.takeIf { it.need == need.name && it.asked == language && it.ranges == ranges }
        val work = kept ?: CaptionWork(need.name, language, ranges, ranges.first().first)
        val pack = CaptionModel.packFor(language)
        // the app died three times in the same place: a damaged model can do that; else the clip waits to be asked for again
        if (work.tries >= 3) {
            if (CaptionModel.check(pack)) { file.delete(); return false }
            fail(clip.id, "This clip couldn't be listened to")
            return true
        }

        val pieces = ranges.associateWith { (a, b) -> runBlocking { phone.audio(r, clip, a, b) } }
        if (pieces.values.any { it.isEmpty() }) { fail(clip.id, "Its audio isn't on this phone"); return true }
        // only one model is ever in memory
        if (engine != 0L && engineModel != pack.file(0).path) unload()
        if (engine == 0L) {
            if (System.nanoTime() < memoryWait || !phone.roomInMemory()) return false
            making.value = clip.id to CaptionListen.percent(work)
            // a model that takes the app down with it isn't loaded for ever
            val tried = work.copy(tries = work.tries + 1)
            keepWork(file, tried)
            engine = runCatching {
                CaptionNative.open(pack.file(0).path, pack.file(1).path, (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 4))
            }.getOrDefault(0L)
            engineModel = pack.file(0).path
            keepWork(file, work)
            if (engine == 0L) {
                // a model damaged since it was checked is offered again; else it was the memory
                if (!CaptionModel.check(pack)) { memoryWait = System.nanoTime() + 300_000_000_000L; fail(clip.id, NO_MEMORY) }
                return false
            }
        }
        making.value = clip.id to CaptionListen.percent(work)
        val handle = engine
        CaptionNative.stopping(handle, false)
        // still wanted: the clip is there, and captions weren't turned off
        fun wanted() = ClipStore.recordings.value.any { rec -> rec.clips.any { it.id == clip.id } } &&
            (CaptionSettings.on.value || clip.id in asked.value) && CaptionSettings.language.value == language &&
            CaptionModel.stateFor(language).ready
        val go = { quiet() && wanted() }
        // where the listening is, as the watcher reads it from its own thread
        val now = java.util.concurrent.atomic.AtomicReference(work to 0L)
        val watch = watcher.scheduleWithFixedDelay({
            runCatching {
                if (!go()) CaptionNative.stopping(handle, true)
                else now.get().let { (w, length) -> making.value = clip.id to CaptionListen.percent(w, length * CaptionNative.percent(handle) / 100) }
            }
        }, 250, 250, TimeUnit.MILLISECONDS)
        val done = try {
            val ear = object : CaptionEar {
                override fun speech(sound: FloatArray) = CaptionNative.speech(handle, sound, sound.size)
                    ?.let { f -> List(f.size / 2) { f[it * 2].toLong() to f[it * 2 + 1].toLong() } }

                override fun hear(sound: FloatArray, atMs: Long, language: String) =
                    CaptionNative.transcribe(handle, sound, sound.size, language)?.let { Heard.read(it, atMs) }
            }
            var unreadable = false
            val out = CaptionListen.listen(work, ear, sound = { a, b ->
                val of = pieces.entries.first { a >= it.key.first && b <= it.key.second }.value
                CaptionSound.read(of, a, b, go, phone::decode).also { if (it == null && go()) unreadable = true }
            }, keep = CaptionListen.wanted(had, need), go = go, save = { now.set(it to 0L); keepWork(file, it) },
                newId = { UUID.randomUUID().toString().take(8) }, heard = { w, ms -> now.set(w to ms) })
            if (out == null && unreadable) { fail(clip.id, "Its audio couldn't be read"); return true }
            // not stopped on purpose: the listener gave up
            if (out == null && go()) { fail(clip.id, "Couldn't write captions for this clip"); return true }
            out
        } finally {
            watch.cancel(false)
            // the watcher is done with the handle before anything can free it
            runCatching { watcher.submit {}.get() }
            usedAt = System.nanoTime()
        } ?: return false
        if (ClipStore.recordings.value.any { rec -> rec.clips.any { it.id == clip.id } }) {
            CaptionStore.change(clip.id) { CaptionListen.finished(clip.id, it, done, need, System.currentTimeMillis()) }
            // placed as it was when listened to; if it has moved since, the captions follow
            CaptionStore.anchor(clip)
            CaptionStore.follow(ClipStore.recordings.value)
            remember { it - clip.id }
        }
        file.delete()
        return true
    }

    private fun keepWork(file: File, work: CaptionWork) {
        SafeWrite.text(file, json.encodeToString(CaptionWork.serializer(), work))
    }
}
