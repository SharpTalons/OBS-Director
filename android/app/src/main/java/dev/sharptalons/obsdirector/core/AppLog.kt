package dev.sharptalons.obsdirector.core

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import androidx.core.content.FileProvider
import dev.sharptalons.obsdirector.update.Updates
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The app's own log, for finding out why something went wrong (the app stopping by itself, a clip
 * with no audio). It is kept on this phone only and leaves it only when the person shares it:
 *
 * - **Events** (connecting, losing the PC, clips, sessions, errors) go to `logs/log.txt`, which
 *   rolls over at 512 KB and keeps the last few files.
 * - **A crash** writes `logs/crash-<time>.txt` with the stack trace and the last 5 minutes of events.
 * - **Why Android ended the app**: each start reads Android's record of how the previous process
 *   ended (low memory, killed by the system, the user swiping it away, a crash...) and logs it.
 * - **A heartbeat** every minute says the app is alive, with the connection state and memory.
 *
 * [export] gathers all of it, with the phone and app versions, into one text file to share.
 */
object AppLog {
    private const val MAX_FILE = 512 * 1024L
    private const val KEEP_FILES = 3
    private const val RECENT_MS = 5 * 60_000L
    private const val RING_MS = 10 * 60_000L
    private const val RING_LINES = 4000
    private const val MAX_CRASH_FILES = 10

    private class Entry(val at: Long, val text: String)

    private val stampFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    }

    private val ring = java.util.ArrayDeque<Entry>()
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "obs-director-log").apply { isDaemon = true } }
    private var app: Context? = null
    private var dir: File? = null

    /** What the app is doing right now, in one line (set by the Director); added to each heartbeat. */
    @Volatile var stateLine: (() -> String)? = null

    /** Set at start when Android ended the previous run on its own (not the person); null otherwise. */
    @Volatile var unexpectedExit: String? = null
        private set

    private fun stamp(ms: Long): String = stampFormat.get()!!.format(Date(ms))

    /**
     * While true the oldest log file isn't thrown away: a rescue reads them all. True from the start until the list is
     * known to be whole.
     */
    @Volatile var holdOldLogs = true

    fun i(tag: String, msg: String) = log('I', tag, msg, null)
    fun w(tag: String, msg: String, t: Throwable? = null) = log('W', tag, msg, t)
    fun e(tag: String, msg: String, t: Throwable? = null) = log('E', tag, msg, t)

    fun log(level: Char, tag: String, msg: String, t: Throwable?) {
        val now = System.currentTimeMillis()
        val text = buildString {
            append(stamp(now)).append(' ').append(level).append(' ').append(tag).append(": ").append(msg)
            if (t != null) append('\n').append(android.util.Log.getStackTraceString(t).trimEnd())
        }
        runCatching { android.util.Log.println(when (level) { 'E' -> android.util.Log.ERROR; 'W' -> android.util.Log.WARN; else -> android.util.Log.INFO }, "OBSDirector", "$tag: $msg") }
        synchronized(ring) {
            ring.addLast(Entry(now, text))
            while (ring.size > RING_LINES || (ring.isNotEmpty() && now - ring.first.at > RING_MS)) ring.removeFirst()
        }
        if (dir != null) writer.execute { append(text) }
    }

    fun init(context: Context) {
        val c = context.applicationContext
        app = c
        dir = File(c.filesDir, "logs").apply { mkdirs() }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { crash(thread, error) }
            // a change to the clips still on its way to storage gets there first
            runCatching { SafeWrite.flush(1_000) }
            previous?.uncaughtException(thread, error)
        }
        i("app", "Started. OBS Director ${Updates.CURRENT_VERSION} on ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        logExitReasons(c)
        Thread({
            while (true) {
                try { Thread.sleep(60_000) } catch (_: InterruptedException) { return@Thread }
                val rt = Runtime.getRuntime()
                val usedMb = (rt.totalMemory() - rt.freeMemory()) / 1_048_576
                val state = runCatching { stateLine?.invoke() }.getOrNull() ?: ""
                i("alive", "heap ${usedMb}/${rt.maxMemory() / 1_048_576} MB. $state")
            }
        }, "obs-director-heartbeat").apply { isDaemon = true }.start()
    }

    // ------------------------------------------------------------------ files

    private fun append(text: String) {
        val d = dir ?: return
        try {
            val f = File(d, "log.txt")
            // (but never without end)
            if (f.length() > if (holdOldLogs) 16 * MAX_FILE else MAX_FILE) rotate(d)
            FileWriter(f, true).use { it.write(text); it.write("\n") }
        } catch (_: Throwable) { /* logging must never break the app */ }
    }

    private fun rotate(d: File) {
        for (n in KEEP_FILES downTo 1) {
            val from = if (n == 1) File(d, "log.txt") else File(d, "log.${n - 1}.txt")
            val to = File(d, "log.$n.txt")
            if (n == KEEP_FILES) to.delete()
            if (from.exists()) from.renameTo(to)
        }
    }

    private fun crash(thread: Thread, error: Throwable) {
        val d = dir ?: return
        val now = System.currentTimeMillis()
        val head = "${stamp(now)} E crash: Uncaught ${error.javaClass.name} on thread ${thread.name}: ${error.message}\n" +
            android.util.Log.getStackTraceString(error).trimEnd()
        append(head) // straight away: the process is about to end
        val body = buildString {
            append(head).append("\n\nLast 5 minutes of events:\n")
            synchronized(ring) { ring.filter { now - it.at <= RECENT_MS }.forEach { append(it.text).append('\n') } }
            val state = runCatching { stateLine?.invoke() }.getOrNull()
            if (!state.isNullOrBlank()) append("\nState: ").append(state).append('\n')
        }
        File(d, "crash-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(now))}.txt").writeText(body)
        d.listFiles { f -> f.name.startsWith("crash-") }?.sortedBy { it.name }?.dropLast(MAX_CRASH_FILES)?.forEach { it.delete() }
    }

    // ------------------------------------------------------------------ why Android ended the app

    private fun exitReasonName(reason: Int): String = when (reason) {
        1 -> "the app exited itself"
        2 -> "killed by a signal"
        3 -> "Android was short of memory (low memory)"
        4 -> "a crash (uncaught exception)"
        5 -> "a native crash"
        6 -> "the app stopped responding (ANR)"
        7 -> "failed to start"
        8 -> "a permission was changed"
        9 -> "Android stopped it for using too many resources"
        10 -> "the person closed it from Android"
        11 -> "the person force-stopped it"
        12 -> "something it depends on stopped"
        13 -> "another reason"
        14 -> "frozen by Android's battery saver"
        15 -> "a package was updated or removed"
        else -> "unknown"
    }

    private fun logExitReasons(c: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        try {
            val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val sp = c.getSharedPreferences("applog", Context.MODE_PRIVATE)
            val seen = sp.getLong("lastExitAt", 0L)
            var newest = seen
            for (e in am.getHistoricalProcessExitReasons(c.packageName, 0, 10).sortedBy { it.timestamp }) {
                if (e.timestamp <= seen) continue
                newest = maxOf(newest, e.timestamp)
                // installing an update stops the old app; Android reports that as "unknown" with this note
                val updated = e.reason == 15 || e.description?.contains("PackageUpdate", ignoreCase = true) == true
                // nothing on screen and no service running (you'd left
                // it idle): Android tidying such an app away to free memory is normal, not a fault
                val idle = e.importance >= ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED
                val fault = e.reason in 4..7 // crash, native crash, not responding, failed to start
                val why = when {
                    updated -> "the app was updated"
                    idle && !fault -> exitReasonName(e.reason) + ", while it was idle in the background (normal)"
                    else -> exitReasonName(e.reason)
                }
                val on = if (!fault && (updated || idle || e.reason == 10 || e.reason == 11 || e.reason == 1)) 'I' else 'W'
                log(on, "exit", "The previous run ended at ${stamp(e.timestamp)}: $why. Android's note: ${e.description ?: "none"}. " +
                    "Status ${e.status}, importance ${e.importance}, memory use ${e.rss / 1024} MB.", null)
                if (on == 'W') unexpectedExit = why
            }
            sp.edit().putLong("lastExitAt", newest).apply()
        } catch (t: Throwable) {
            w("exit", "Couldn't read why the previous run ended", t)
        }
    }

    // ------------------------------------------------------------------ export

    private fun batteryLine(c: Context): String {
        val ignoring = runCatching { c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName) }.getOrNull()
        return when (ignoring) {
            true -> "unrestricted (Android won't limit it in the background)"
            false -> "optimised (Android may stop it in the background)"
            null -> "unknown"
        }
    }

    /** True when Android is not limiting the app's battery use in the background. */
    fun batteryUnrestricted(c: Context): Boolean =
        runCatching { c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName) }.getOrDefault(false)

    /** Everything worth knowing about a problem, as one text. */
    fun report(): String {
        val c = app
        val d = dir
        return buildString {
            append("OBS Director log\n")
            append("Made: ").append(stamp(System.currentTimeMillis())).append('\n')
            append("App: ").append(Updates.CURRENT_VERSION).append("   Plugin: ").append(Director.pluginVersion.ifBlank { "not connected" }).append('\n')
            append("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
            if (c != null) append("Battery use for this app: ").append(batteryLine(c)).append('\n')
            val state = runCatching { stateLine?.invoke() }.getOrNull()
            if (!state.isNullOrBlank()) append("Now: ").append(state).append('\n')
            if (c != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                append("\n== How Android says earlier runs ended (newest first) ==\n")
                runCatching {
                    val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                    val all = am.getHistoricalProcessExitReasons(c.packageName, 0, 15)
                    if (all.isEmpty()) append("(none recorded)\n")
                    for (e in all) append("${stamp(e.timestamp)}  ${exitReasonName(e.reason)}  note: ${e.description ?: "none"}  status ${e.status}  importance ${e.importance}  memory ${e.rss / 1024} MB\n")
                }.onFailure { append("(couldn't read: ${it.message})\n") }
            }
            if (c != null) append("\n== Recordings ==\n").append(runCatching { recordingsPart(c.filesDir) }.getOrElse { "(couldn't read)\n" })
            if (d != null) {
                val crashes = d.listFiles { f -> f.name.startsWith("crash-") }?.sortedBy { it.name } ?: emptyList()
                append("\n== Crashes (${crashes.size}) ==\n")
                for (f in crashes) append("--- ${f.name}\n").append(runCatching { f.readText() }.getOrDefault("(unreadable)")).append('\n')
                append("\n== Events, oldest first ==\n")
                val files = (KEEP_FILES downTo 1).map { File(d, "log.$it.txt") } + File(d, "log.txt")
                for (f in files) if (f.exists()) append(runCatching { f.readText() }.getOrDefault("")).append('\n')
            }
        }
    }

    /** Sizes, times and counts only, of the list, its copies and the sound: no name of a clip and no note. */
    internal fun recordingsPart(files: File): String = buildString {
        val lists = files.listFiles { f -> f.isFile && f.name.startsWith("recordings.") }.orEmpty().sortedBy { it.name } +
            File(files, "rescue").listFiles { f -> f.name.startsWith("recordings.") }.orEmpty()
        if (lists.none { it.name == "recordings.json" }) append("recordings.json: not there\n")
        for (f in lists) append("${if (f.parentFile == files) "" else "rescue/"}${f.name}: ${f.length()} bytes, ${stamp(f.lastModified())}\n")
        val recs = ClipStore.recordings.value
        append("List trusted: ${if (ClipStore.loadedOk) "yes" else "no"}. Entries: ${recs.size}. Clips: ${recs.sumOf { it.clips.size }}.\n")
        for (name in listOf("sessions", "clipaudio", "repaired", "aac", "studio", "loudness")) {
            val all = File(files, name).walkTopDown().filter { it.isFile }.toList()
            append("$name: ${all.size} files, ${all.sumOf { it.length() }} bytes\n")
        }
    }

    /** Writes the report to a file ready to share. */
    fun export(c: Context): File {
        val dirOut = File(c.filesDir, "exports").apply { mkdirs() }
        dirOut.listFiles { f -> f.name.startsWith("OBS-Director-log-") }?.forEach { it.delete() }
        val out = File(dirOut, "OBS-Director-log-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.txt")
        out.writeText(report())
        return out
    }

    /** Saves the log straight into its own folder on the phone (OBS Director › Logs); the message can send it on. */
    suspend fun saveToPhone(c: Context) {
        var file: File? = null
        val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val f = export(c).also { file = it }
                SavedFiles.save(c, f, SavedFiles.LOGS, f.name, "text/plain")?.let { SavedFiles.wordsFor(c, it.toString(), SavedFiles.LOGS) }
            }.onFailure { e("log", "Couldn't save the log", it) }.getOrNull()
        }
        val send: Pair<String, () -> Unit>? = file?.takeIf { it.isFile }?.let { f ->
            "Send" to { ShareOut.open(c, f, "text/plain", "Send the log", subject = "OBS Director log") }
        }
        if (saved != null) Director.toast("Log saved to $saved", action = send)
        // not saved: it must still be had, so it is handed over to be sent
        else if (send != null) { Director.toast("Couldn't save the log. Send it instead.", action = send); send.second() }
        else {
            // not even a file (no room left): the report itself, as text
            val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { report().takeLast(200_000) }.getOrDefault("") }
            val share = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
            runCatching { c.startActivity(android.content.Intent.createChooser(share, "Send the log").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { Director.toast("Couldn't save the log.") }
        }
    }

    /** Deletes the saved log and crash files (the next events start a fresh log). */
    fun clear() {
        synchronized(ring) { ring.clear() }
        writer.execute { dir?.listFiles()?.forEach { it.delete() } }
    }

    /** Size of the saved log, for Settings. */
    fun sizeKb(): Long = (dir?.listFiles()?.sumOf { it.length() } ?: 0L) / 1024
}
