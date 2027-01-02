package dev.sharptalons.obsdirector.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File

/** Every clip's captions, a file per clip in filesDir/captions. */
object CaptionStore {
    private val state = MutableStateFlow<Map<String, Captions>>(emptyMap())
    val all: StateFlow<Map<String, Captions>> get() = state

    /** by clip: the own copy of its sound and where in the session that began, as last seen (see [follow]) */
    private val anchors = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    @Volatile private var dir: File? = null
    @Volatile internal var loaded = false
        private set

    /** Read behind, on the writer thread; [all] fills as soon as they are read. */
    fun load(context: Context) {
        val folder = File(context.filesDir, "captions")
        dir = folder
        SafeWrite.after { load(folder) }
    }

    /** A file that can't be read is kept aside and left out. */
    internal fun load(folder: File) {
        dir = folder
        val found = HashMap<String, Captions>()
        folder.listFiles { f -> f.name.endsWith(".json") }.orEmpty().forEach { f ->
            runCatching {
                val o = json.parseToJsonElement(f.readText()).jsonObject
                val c = json.decodeFromJsonElement(Captions.serializer(), o)
                val own = o["ownFile"]?.jsonPrimitive?.content
                val from = o["ownFromMs"]?.jsonPrimitive?.longOrNull
                if (own != null && from != null) anchors.putIfAbsent(c.clip, own to from)
                c
            }.onSuccess { found[it.clip] = it }
                .onFailure { SafeWrite.setAside(f); AppLog.w("captions", "Couldn't read ${f.name}: ${it.message}") }
        }
        synchronized(this) {
            // (anything saved meanwhile is newer than what was read)
            state.value = found + state.value
            loaded = true
        }
    }

    /** for tests */
    internal fun forget() { state.value = emptyMap(); anchors.clear(); loaded = false; dir = null }

    fun of(clipId: String): Captions? = state.value[clipId]

    /** the free bytes where captions are kept */
    internal fun room(): Long = dir?.let { d -> generateSequence(d) { it.parentFile }.firstOrNull { it.exists() }?.usableSpace } ?: Long.MAX_VALUE

    /** The person's changes (and what was made): shown at once, written behind, never left half written. */
    @Synchronized
    fun save(c: Captions) {
        state.value = state.value + (c.clip to c)
        write(c.clip)
    }

    /** [change] made to what is there now, in one step, so nothing the person saved meanwhile is lost. */
    @Synchronized
    internal fun change(clipId: String, change: (Captions?) -> Captions?): Captions? = change(of(clipId))?.also(::save)

    @Synchronized
    fun remove(clipId: String) {
        if (clipId !in state.value) return
        state.value = state.value - clipId
        anchors -= clipId
        write(clipId)
    }

    /** [clip]'s captions were made from sound placed as it is here. */
    @Synchronized
    fun anchor(clip: Clip) {
        if (clip.ownFile.isEmpty() || of(clip.id) == null) return
        val now = clip.ownFile to clip.ownFromMs
        if (anchors.put(clip.id, now) != now) write(clip.id)
    }

    /**
     * A clip moved in session time (a rescue found its exact place) takes its captions with it. The sign of that: the same
     * file of its own sound, whose content never changes, is now said to begin somewhere else.
     */
    @Synchronized
    fun follow(recordings: List<Recording>) {
        if (state.value.isEmpty()) return
        for (r in recordings) for (clip in r.clips) {
            val c = of(clip.id) ?: continue
            val was = anchors[clip.id]
            if (was == null || was.first != clip.ownFile) { anchor(clip); continue }
            val by = clip.ownFromMs - was.second
            if (by == 0L) continue
            anchors[clip.id] = clip.ownFile to clip.ownFromMs
            fun at(ms: Long) = maxOf(0, ms + by)
            save(c.copy(fromMs = at(c.fromMs), toMs = at(c.toMs), lines = c.lines.map { l ->
                l.copy(fromMs = at(l.fromMs), toMs = at(l.toMs), words = l.words.map { it.copy(fromMs = at(it.fromMs), toMs = at(it.toMs)) })
            }))
        }
    }

    /** [clip] now stands [by] later in session time: its captions too, once, however often this is asked. */
    @Synchronized
    fun shift(clip: Clip, by: Long) {
        val c = of(clip.id) ?: return
        anchors[clip.id] = clip.ownFile to clip.ownFromMs
        // moved already: nearer to where the clip is now than to where it was
        if (kotlin.math.abs(c.fromMs - clip.startMs) <= kotlin.math.abs(c.fromMs + by - clip.startMs)) return write(clip.id)
        save(c.copy(fromMs = c.fromMs + by, toMs = c.toMs + by, lines = c.lines.map { l ->
            l.copy(fromMs = l.fromMs + by, toMs = l.toMs + by, words = l.words.map { it.copy(fromMs = it.fromMs + by, toMs = it.toMs + by) })
        }))
    }

    /** Save as copy: the copy has the same words. */
    @Synchronized
    fun copy(from: String, to: String) { of(from)?.let { save(it.copy(clip = to)) } }

    /** The captions of the clips in [recordings], newest first, for a backup; kept well under what a restore reads. */
    fun forBackup(recordings: List<Recording>, most: Long = 16_000_000): List<Captions> {
        val here = recordings.flatMapTo(HashSet()) { r -> r.clips.map { it.id } }
        var size = 0L
        return all.value.values.filter { it.clip in here }.sortedWith(compareByDescending<Captions> { it.madeAt }.thenBy { it.clip })
            .takeWhile { c -> size += 200 + c.lines.sumOf { l -> 100L + l.words.sumOf { 60L + it.text.length * 3 } } +
                c.tracks.sumOf { t -> t.lines.sumOf { 120L + (it.text.length + it.was.length) * 3 } }; size <= most }
    }

    /** From a backup: for clips that are here and have none. */
    @Synchronized
    fun takeIn(captions: List<Captions>, recordings: List<Recording>) {
        val here = recordings.flatMapTo(HashSet()) { r -> r.clips.map { it.id } }
        captions.filter { it.clip in here && of(it.clip) == null }.forEach(::save)
    }

    private fun fileOf(folder: File, clipId: String) =
        File(folder, clipId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")

    /** The writer thread's job for a clip: as it is when its turn comes (there, or gone). */
    private fun write(clipId: String) {
        val folder = dir ?: return
        val file = fileOf(folder, clipId)
        SafeWrite.later("captions:${file.path}") {
            val c = of(clipId)
            if (c == null) { file.delete(); return@later }
            val o = json.encodeToJsonElement(Captions.serializer(), c).jsonObject
            val own = anchors[clipId]?.let { mapOf("ownFile" to JsonPrimitive(it.first), "ownFromMs" to JsonPrimitive(it.second)) }.orEmpty()
            SafeWrite.text(file, JsonObject(o + own).toString())
        }
    }
}

/** Session time [ms] as this clip plays it: 0 is its start, cut-outs taken away; a time inside one is where it was. */
fun Clip.playingAt(ms: Long): Long = keptParts().sumOf { (a, b) -> (minOf(ms, b) - a).coerceAtLeast(0) }

/** The session time that plays at [playingMs]; the other way round from [playingAt]. At a cut, the far side of it. */
fun Clip.sessionAt(playingMs: Long): Long {
    var left = playingMs.coerceAtLeast(0)
    val parts = keptParts()
    for ((a, b) in parts) {
        if (left < b - a) return a + left
        left -= b - a
    }
    return parts.lastOrNull()?.second ?: startMs
}

/**
 * The lines that show in [clip] as it is cut now, in its playing time. A word goes when its middle is in a cut-out or
 * outside the clip; a line with no word left goes; one across a cut stays one line.
 */
fun Captions.playing(clip: Clip): List<CaptionLine> {
    val kept = clip.keptParts()
    return lines.mapNotNull { line ->
        val words = line.words.filter { w -> val mid = (w.fromMs + w.toMs) / 2; kept.any { mid >= it.first && mid < it.second } }
        if (words.isEmpty()) return@mapNotNull null
        // a line's own ends have a little air around its words, which stays unless a word there went
        val from = if (words.first() == line.words.first()) line.fromMs else words.first().fromMs
        val to = if (words.last() == line.words.last()) line.toMs else words.last().toMs
        val a = clip.playingAt(from)
        val b = clip.playingAt(to)
        if (b <= a) return@mapNotNull null
        line.copy(fromMs = a, toMs = b, words = words.map {
            it.copy(fromMs = clip.playingAt(it.fromMs).coerceIn(a, b), toMs = clip.playingAt(it.toMs).coerceIn(a, b))
        })
    }.sortedBy { it.fromMs }
}
