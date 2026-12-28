package dev.sharptalons.obsdirector.core

import android.content.Context
import androidx.core.content.edit
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.security.MessageDigest

/**
 * Brings OBS recordings' AAC copies (made by the plugin on the PC when each recording stops) to
 * this phone, for the ones marked "Sync when it stops" or "Sync to this phone".
 *
 * The queue is kept on disk, so a sync carries on from where it stopped after the Wi-Fi drops,
 * the app closes, OBS closes or the phone turns off: the file comes in as <name>.m4a.part and
 * the rest is asked for with Range (and If-Range, so a copy made again isn't added to an old
 * half). A copy is used only once its size and SHA-256 match the PC's catalog.
 *
 * It never gets in the way of listening: it waits while you listen during an OBS recording,
 * keeps to 8 Mb/s otherwise, and stops for 10 s after any dropout in the live mix.
 *
 * With a plugin from before 0.10.0 (no catalog) it falls back to the manual Save as AAC.
 */
@android.annotation.SuppressLint("StaticFieldLeak") // holds only the application context
object SyncManager {
    private const val RATE_BYTES_PER_S = 1_000_000L // 8 Mb/s
    private const val DROPOUT_PAUSE_MS = 10_000L
    private const val RECONCILE_EVERY_MS = 5 * 60_000L

    // the application context, which lives as long as the app: not a leak
    @android.annotation.SuppressLint("StaticFieldLeak")
    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val wake = Channel<Unit>(Channel.CONFLATED)

    private val state = MutableStateFlow<Map<String, ObsRecordingSync>>(emptyMap())
    val syncs: StateFlow<Map<String, ObsRecordingSync>> get() = state

    /** Why fetching is waiting right now: "listening", "offline", "dropout", or null. */
    private val pausedState = MutableStateFlow<String?>(null)
    val paused: StateFlow<String?> get() = pausedState

    /** Whether the PC's plugin keeps a catalog (0.10.0 on): null until known on this connection. */
    @Volatile var supported: Boolean? = null
        private set

    private val file get() = File(app.filesDir, "sync.json")
    private val lock = Any()

    fun init(context: Context) {
        app = context.applicationContext
        loadTimes()
        if (file.exists() && runCatching { json.decodeFromString<List<ObsRecordingSync>>(file.readText()) }.isFailure) SafeWrite.setAside(file)
        runCatching {
            val list: List<ObsRecordingSync> = json.decodeFromString(file.readText())
            state.value = list.associateBy { it.file }.mapValues { Sync.reduce(it.value, Sync.Event.Restart) }
        }
        scope.launch { worker() }
        scope.launch {
            while (true) {
                delay(RECONCILE_EVERY_MS)
                if (Director.link.value == LinkState.CONNECTED) reconcile()
            }
        }
    }

    fun of(file: String): ObsRecordingSync = state.value[file] ?: ObsRecordingSync(file)

    private fun apply(file: String, e: Sync.Event) {
        synchronized(lock) {
            val cur = state.value[file] ?: ObsRecordingSync(file)
            val next = Sync.reduce(cur, e)
            if (next != cur) state.value = state.value + (file to next)
        }
        persist()
    }

    private fun persist() {
        val store = file
        // said often while a copy comes in: only the latest is written, off this thread
        SafeWrite.later(store.path) { SafeWrite.text(store, json.encodeToString(state.value.values.filter { it.state != Sync.NONE })) }
    }

    // ---------------------------------------------------------------- from Director

    /** Connected (again): find out what the PC has, then carry on. */
    fun onConnected() {
        supported = null
        scope.launch { reconcile(); wake.trySend(Unit) }
    }

    fun onDisconnected() { wake.trySend(Unit) }

    /** The PC made a copy (sent to every device): fetch it if this phone wants it. */
    fun onAacReady(d: JsonObject) {
        val f = d["file"]?.jsonPrimitive?.content ?: return
        val sha = d["sha256"]?.jsonPrimitive?.content ?: return // an old plugin: the manual path handles it
        val cur = of(f)
        if (cur.state == Sync.NONE || cur.state == Sync.SYNCED) return
        apply(f, Sync.Event.Catalog("ready", true, false, d.long("bytes"), sha, d.str("token"), d.int("port", 4470),
            d.int("track", 0), d.bool("trackMatchesLive")))
        wake.trySend(Unit)
    }

    fun onAacFailed(file: String) {
        val cur = of(file)
        if (cur.state == Sync.WANTED || cur.state == Sync.WAITING_PC) apply(file, Sync.Event.Failed("pc_failed"))
    }

    /** A recording started: marked for this phone if Settings say so. */
    fun onRecordingStarted(file: String) {
        if (file.isBlank() || !Prefs.settings.value.syncDefault) return
        if (of(file).state == Sync.NONE) want(file, true)
    }

    /** A recording stopped: with an old plugin, a marked one is fetched the old way. */
    fun onRecordingStopped(file: String) {
        if (supported == false && of(file).state == Sync.WANTED) Director.saveAac(file)
    }

    // ---------------------------------------------------------------- what the person does

    /** "Sync when it stops" or "Sync to this phone" (on), or unmarked (off). */
    fun want(file: String, on: Boolean) {
        apply(file, if (on) Sync.Event.Mark else Sync.Event.Unmark)
        scope.launch {
            val r = Director.rpc("recording.sync.want", mapOf("file" to JsonPrimitive(file), "want" to JsonPrimitive(on)))
            when {
                r == null -> {} // not connected: told on the next connection
                r.ok() -> r.data()?.let { applyCatalog(it) }
                r.error() == "unknown_command" -> {
                    supported = false
                    // an old plugin: a finished recording is saved the old way now, a running one when it stops
                    if (on && !(Director.status.value.recActive && Director.status.value.file == file)) Director.saveAac(file)
                }
                else -> apply(file, Sync.Event.Failed(r.error() ?: "failed"))
            }
            wake.trySend(Unit)
        }
    }

    /** Try a failed or vanished one again. */
    fun retry(file: String) = want(file, true)

    /** The copy on this phone was deleted (⋯ Delete): it isn't synced any more. */
    fun forget(file: String) {
        synchronized(lock) { state.value = state.value - file }
        File(Director.aacFile(file).path + ".part").delete()
        persist()
    }

    /**
     * Its sound is in its sessions ([SessionSwap]): still synced (the PC hears no different), the copy let go of. That is
     * noted on disk before the file goes, so it is never taken for lost and fetched again.
     */
    fun takeIn(file: String) {
        synchronized(lock) {
            val cur = state.value[file]?.takeIf { it.state == Sync.SYNCED } ?: return
            state.value = state.value + (file to cur.copy(takenIn = true, localPath = ""))
        }
        persist()
        SafeWrite.flush()
        Director.aacFile(file).delete()
    }

    /** [of]'s state for a clip that still wants the copy's sound: one that was let go of has to be asked for. */
    fun stateFor(file: String): String = of(file).let { if (it.takenIn) Sync.NONE else it.state }

    // ---------------------------------------------------------------- the PC's catalog

    private val timesState = MutableStateFlow<List<dev.sharptalons.obsdirector.ui.RecTimes>>(emptyList())
    /** every recording the PC knows of, kept so the date boxes don't move while it is away */
    internal val times: StateFlow<List<dev.sharptalons.obsdirector.ui.RecTimes>> get() = timesState
    private val timesStore get() = app.getSharedPreferences("recordingTimes", Context.MODE_PRIVATE)

    private fun loadTimes() {
        timesState.value = timesStore.all.mapNotNull { (file, v) ->
            // start, length and, from 0.40 on, end
            val kept = (v as? String)?.split(',') ?: return@mapNotNull null
            dev.sharptalons.obsdirector.ui.RecTimes(file, kept[0].toLongOrNull() ?: return@mapNotNull null, kept.getOrNull(1)?.toLongOrNull() ?: 0,
                endedAt = kept.getOrNull(2)?.toLongOrNull() ?: 0)
        }
    }

    private fun keepTimes(list: List<dev.sharptalons.obsdirector.ui.RecTimes>) {
        if (list.toSet() == timesState.value.toSet()) return
        timesState.value = list
        timesStore.edit {
            clear()
            list.forEach { putString(it.file, "${it.startedAt},${it.lengthMs},${it.endedAt}") }
        }
    }

    private val lengths = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** how long OBS recording [file] really is, as the PC measured it; 0 when it hasn't said */
    fun trueLength(file: String): Long = lengths[file] ?: 0

    /** Asks the PC for its recordings and takes in what it says; false when it didn't answer. */
    suspend fun reconcile(): Boolean {
        val r = Director.rpc("recordings.list", emptyMap()) ?: return false
        if (!r.ok()) {
            if (r.error() == "unknown_command") supported = false
            return r.error() !in Director.NO_ANSWER
        }
        supported = true
        val d = r.data() ?: return false
        val port = d.int("port", 4470)
        val seen = HashSet<String>()
        val pcTimes = ArrayList<dev.sharptalons.obsdirector.ui.RecTimes>()
        for (el in runCatching { d["recordings"]!!.jsonArray }.getOrDefault(emptyList())) {
            val o = runCatching { el.jsonObject }.getOrNull() ?: continue
            seen += o.str("file")
            if (o.long("startedAt") > 0) pcTimes += dev.sharptalons.obsdirector.ui.RecTimes(o.str("file"), o.long("startedAt"), o.long("durationMs"), endedAt = o.long("endedAt"))
            o.long("durationMs").let { if (it > 0) lengths[o.str("file")] = it }
            applyCatalog(o, port)
        }
        keepTimes(pcTimes)
        // marked here while the PC couldn't be told: tell it now
        for (s in state.value.values) if (s.state == Sync.WANTED && s.file in seen && s.token.isEmpty())
            Director.rpc("recording.sync.want", mapOf("file" to JsonPrimitive(s.file), "want" to JsonPrimitive(true)))?.data()?.let { applyCatalog(it, port) }
        // a synced copy deleted from the phone since: no longer synced
        for (s in state.value.values) if (s.state == Sync.SYNCED && !s.takenIn && !Director.aacFile(s.file).exists()) forget(s.file)
        return true
    }

    private fun applyCatalog(o: JsonObject, port: Int = 4470) {
        val f = o.str("file").ifBlank { return }
        o.long("durationMs").let { if (it > 0) lengths[f] = it }
        val aac = runCatching { o["aac"]!!.jsonObject }.getOrNull() ?: return
        val wantedHere = o.bool("syncWanted")
        val cur = of(f)
        if (cur.state == Sync.NONE && !wantedHere) return
        if (cur.state == Sync.NONE) apply(f, Sync.Event.Mark)
        apply(f, Sync.Event.Catalog(aac.str("state"), wantedHere, o.bool("synced"), aac.long("bytes"), aac.str("sha256"),
            aac.str("token"), port, aac.int("track", 0), aac.bool("trackMatchesLive")))
    }

    // ---------------------------------------------------------------- fetching

    private suspend fun worker() {
        while (true) {
            withTimeoutOrNull(5_000) { wake.receive() }
            val next = state.value.values.firstOrNull { Sync.fetchable(it) }
            if (next == null) { pausedState.value = null; continue }
            if (Director.link.value != LinkState.CONNECTED) { pausedState.value = "offline"; continue }
            if (holdBack()) continue
            pausedState.value = null
            runCatching { fetch(next) }.onFailure {
                // the Wi-Fi or the PC went away mid-way: the .part stays, and it carries on later
                if (Director.link.value != LinkState.CONNECTED) pausedState.value = "offline"
            }
        }
    }

    /** True while syncing must wait so the live mix isn't disturbed (D5). */
    private fun holdBack(): Boolean {
        val s = Director.status.value
        if (Director.listening.value && s.recActive) { pausedState.value = "listening"; return true }
        if (SystemClock.elapsedRealtime() - Director.lastDropoutAt < DROPOUT_PAUSE_MS) { pausedState.value = "dropout"; return true }
        return false
    }

    private fun fetch(s: ObsRecordingSync) {
        val ip = Director.pc.value?.ip ?: return
        val out = Director.aacFile(s.file)
        val part = File(out.path + ".part")
        if (s.bytesTotal > 0 && part.length() > s.bytesTotal) part.delete()
        val from = part.length()
        java.net.Socket().use { sock ->
            sock.connect(java.net.InetSocketAddress(ip, s.port), 5000)
            sock.soTimeout = 20_000
            val req = StringBuilder("GET /aac/${s.token} HTTP/1.1\r\nHost: $ip:${s.port}\r\nConnection: close\r\n")
            if (from > 0) {
                req.append("Range: bytes=$from-\r\n")
                if (s.sha256.isNotEmpty()) req.append("If-Range: \"${s.sha256}\"\r\n")
            }
            req.append("\r\n")
            sock.getOutputStream().apply { write(req.toString().toByteArray()); flush() }
            val input = java.io.BufferedInputStream(sock.getInputStream(), 1 shl 16)
            fun line(): String {
                val sb = StringBuilder()
                while (true) { val b = input.read(); if (b < 0 || b == '\n'.code) break; if (b != '\r'.code) sb.append(b.toChar()) }
                return sb.toString()
            }
            val status = line().split(' ').getOrNull(1)?.toIntOrNull() ?: 0
            var contentRange: String? = null
            while (true) {
                val h = line()
                if (h.isEmpty()) break
                if (h.lowercase().startsWith("content-range:")) contentRange = h.substringAfter(':').trim()
            }
            if (status == 404) { apply(s.file, Sync.Event.Catalog("deleted", true, false, 0, "", "", s.port, 0, false)); return }
            if (status == 416) { part.delete(); apply(s.file, Sync.Event.Fetching(0, s.bytesTotal)); return }
            val at = Http.resumeAt(status, contentRange, from) ?: return
            var got = at
            apply(s.file, Sync.Event.Fetching(got, s.bytesTotal))
            java.io.FileOutputStream(part, at > 0).use { o ->
                val buf = ByteArray(1 shl 16)
                var windowStart = SystemClock.elapsedRealtime()
                var windowBytes = 0L
                var lastSaved = SystemClock.elapsedRealtime()
                while (true) {
                    if (of(s.file).state != Sync.FETCHING) return // unmarked meanwhile
                    if (holdBack()) return // the .part stays; it carries on when listening allows
                    val n = input.read(buf)
                    if (n < 0) break
                    o.write(buf, 0, n)
                    got += n
                    // no faster than 8 Mb/s, so the live mix keeps the Wi-Fi it needs
                    windowBytes += n
                    val now = SystemClock.elapsedRealtime()
                    val due = windowBytes * 1000 / RATE_BYTES_PER_S
                    if (due > now - windowStart) Thread.sleep(due - (now - windowStart))
                    if (now - windowStart > 2000) { windowStart = now; windowBytes = 0 }
                    if (now - lastSaved > 1000) { lastSaved = now; o.flush(); apply(s.file, Sync.Event.Fetching(got, s.bytesTotal)) }
                }
            }
            apply(s.file, Sync.Event.Fetching(got, s.bytesTotal))
        }
        if (s.bytesTotal > 0 && part.length() < s.bytesTotal) return // cut short: carries on next time
        apply(s.file, Sync.Event.Fetched)
        // never trust an unverified file: its size and SHA-256 must match the PC's catalog
        val ok = (s.bytesTotal <= 0 || part.length() == s.bytesTotal) && (s.sha256.isEmpty() || sha256(part) == s.sha256)
        if (!ok) {
            part.delete()
            val again = of(s.file).error == "verify_failed"
            apply(s.file, if (again) Sync.Event.Failed("verify_failed") else Sync.Event.Verified(false, ""))
            return
        }
        out.delete()
        if (!part.renameTo(out)) { apply(s.file, Sync.Event.Failed("write_failed")); return }
        apply(s.file, Sync.Event.Verified(true, out.path))
        scope.launch { Director.rpc("recording.sync.done", mapOf("file" to JsonPrimitive(s.file), "sha256" to JsonPrimitive(s.sha256))) }
        Director.toast("${s.file.substringBeforeLast('.')} synced to this phone")
    }

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun JsonObject.str(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.content }.getOrNull() } ?: ""
    private fun JsonObject.long(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.content.toDouble().toLong() }.getOrNull() } ?: 0L
    private fun JsonObject.int(k: String, d: Int) = this[k]?.let { runCatching { it.jsonPrimitive.content.toDouble().toInt() }.getOrNull() } ?: d
    private fun JsonObject.bool(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.booleanOrNull }.getOrNull() } ?: false
}

private fun JsonObject.ok(): Boolean = this["ok"]?.jsonPrimitive?.content == "true"
private fun JsonObject.data(): JsonObject? = runCatching { this["data"]?.jsonObject }.getOrNull()
private fun JsonObject.error(): String? = runCatching { this["error"]?.jsonPrimitive?.content }.getOrNull()
