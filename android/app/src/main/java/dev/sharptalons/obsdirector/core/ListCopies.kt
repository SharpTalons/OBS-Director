package dev.sharptalons.obsdirector.core

import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Earlier copies of the recordings list: recordings.json.1 (the last good one before this start) and one a day for a
 * week. Read also from what a failed save or an older version left: the .tmp and the set-aside broken file.
 */
internal object ListCopies {
    private const val DAYS = 7
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val DAY = Regex("recordings\\.day-\\d{4}-\\d{2}-\\d{2}\\.json")

    fun previous(dir: File) = File(dir, "recordings.json.1")
    fun days(dir: File) = dir.listFiles { f -> DAY.matches(f.name) }.orEmpty().sortedBy { it.name }

    /** Every file that may hold a list besides recordings.json itself, the newest first. */
    fun all(dir: File): List<File> = (listOf(previous(dir), File(dir, "recordings.json.tmp")) + days(dir) +
        dir.listFiles { f -> f.name.startsWith("recordings.broken") }.orEmpty() +
        File(dir, "rescue").listFiles { f -> f.name.startsWith("recordings.") }.orEmpty())
        .filter { it.isFile && it.length() > 0 }.sortedByDescending { it.lastModified() }

    /** [file]'s list, only if the whole of it reads. */
    fun whole(file: File): List<Recording>? = runCatching { json.decodeFromString<List<Recording>>(file.readText()) }.getOrNull()

    /** The newest copy that reads whole and holds something. */
    fun newestGood(dir: File): List<Recording>? = all(dir).firstNotNullOfOrNull { f -> whole(f)?.takeIf { it.isNotEmpty() } }

    /**
     * Takes [list], just read from recordings.json, into the copies. A list without a clip doesn't replace one that has
     * some.
     */
    fun rotate(dir: File, list: List<Recording>, now: Long = System.currentTimeMillis()) {
        if (list.isEmpty()) return
        val none = list.all { it.clips.isEmpty() }
        fun take(to: File) {
            if (none && to.exists() && whole(to)?.any { it.clips.isNotEmpty() } == true) return
            SafeWrite.text(to, json.encodeToString(list.map { it.copy(envelope = emptyList()) }))
        }
        take(previous(dir))
        val today = File(dir, "recordings.day-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))}.json")
        if (today.exists()) return
        val older = days(dir).lastOrNull()
        if (none && older != null && whole(older)?.any { it.clips.isNotEmpty() } == true) return
        take(today)
        days(dir).dropLast(DAYS).forEach { it.delete() }
    }

    /** What can still be got out of [text]: every whole recording, and of one cut short its whole clips. */
    fun salvage(text: String): List<Recording> {
        val t = text.replace("\u0000", "")
        runCatching { return json.decodeFromString<List<Recording>>(t) }
        val out = ArrayList<Recording>()
        var at = t.indexOf('[') + 1
        if (at <= 0) return out
        while (true) {
            val from = t.indexOf('{', at)
            if (from < 0) break
            val to = end(t, from)
            if (to < 0) { part(t.substring(from))?.let(out::add); break }
            runCatching { json.decodeFromString<Recording>(t.substring(from, to)) }.onSuccess(out::add)
            at = to
        }
        return out
    }

    /** Just past the brace that closes the one at [from]; -1 when the text ends first. */
    private fun end(t: String, from: Int): Int {
        var depth = 0
        var inString = false
        var i = from
        while (i < t.length) {
            val c = t[i]
            if (inString) { if (c == '\\') i++ else if (c == '"') inString = false }
            else when (c) {
                '"' -> inString = true
                '{', '[' -> depth++
                '}', ']' -> if (--depth == 0) return i + 1
            }
            i++
        }
        return -1
    }

    private fun part(t: String): Recording? {
        val name = Regex("\"file\"\\s*:\\s*(\"(?:[^\"\\\\]|\\\\.)*\")").find(t)?.groupValues?.get(1) ?: return null
        val file = runCatching { json.decodeFromString<String>(name) }.getOrNull() ?: return null
        val started = Regex("\"startedAt\"\\s*:\\s*(\\d+)").find(t)?.groupValues?.get(1)?.toLongOrNull() ?: return null
        val clips = ArrayList<Clip>()
        var at = Regex("\"clips\"\\s*:\\s*\\[").find(t)?.range?.last?.plus(1) ?: t.length
        while (at < t.length && t[at] == '{') {
            val to = end(t, at)
            if (to < 0) break
            runCatching { json.decodeFromString<Clip>(t.substring(at, to)) }.onSuccess(clips::add)
            at = to + 1
        }
        return Recording(file = file, startedAt = started, clips = clips, session = file.startsWith("session-"),
            durationMs = clips.maxOfOrNull { it.endMs } ?: 0)
    }
}
