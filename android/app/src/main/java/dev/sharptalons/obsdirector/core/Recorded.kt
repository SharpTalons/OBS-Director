package dev.sharptalons.obsdirector.core

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Which stretches of a rebuilt session OBS recorded, where the list that was lost said so and nothing does now. A stretch is
 * made only where the time and the evidence agree: when a recording began (the PC's word, or its name) and how long it was,
 * and what the app's log said each minute ("recording true" or "false"). Two recordings for one time: neither.
 */
internal object Recorded {
    /** how far a recording's beginning may be from the first minute the log says it was recording */
    private const val NEAR = 150_000L
    /** recordings that share less than this only touch */
    private const val TOUCH = 60_000L
    private const val LEAST = 5_000L

    /** The OBS recordings anything on this phone names. */
    private fun names(dir: File, list: List<Recording>, known: Set<String>): List<String> {
        fun read(name: String) = runCatching { Json.parseToJsonElement(File(dir, name).readText()) }.getOrNull()
        fun keys(name: String) = when (val e = read(name)) {
            is JsonObject -> e.keys.toList()
            is JsonArray -> e.mapNotNull { v -> runCatching { v.jsonPrimitive.content }.getOrNull() }
            else -> emptyList()
        }
        val all = (known + list.filter { !it.session }.map { it.file } + list.flatMap { r -> r.obs.map { it.file } } +
            keys("sent-lists.json") + keys("written-lists.json") + keys("pictures.json") + Rescue.hints(dir).map { it.file })
            .filter { it.isNotBlank() && !it.startsWith("session-") }.distinct()
        // one recording, however it was written down
        return all.distinctBy { it.substringBeforeLast('.') }
    }

    fun stretches(dir: File, list: List<Recording>, starts: Map<String, Long>, lengths: Map<String, Long>,
                  hidden: Set<String> = emptySet(), known: Set<String> = emptySet()): List<Recording> {
        val lost = list.filter { it.rebuilt && it.session && !it.live && !it.startGuessed }
        if (lost.isEmpty()) return list
        val files = names(dir, list, known + starts.keys)
        fun start(f: String) = starts[f]?.takeIf { it > 0 } ?: Rescue.nameDate(f)
        fun length(f: String) = lengths[f]?.takeIf { it > 0 }
            ?: File(File(dir, "aac"), f.substringBeforeLast('.') + ".m4a").takeIf { it.isFile }?.let(Rescue::lengthOf)
        val alive by lazy { RescueLog.read(dir).alive }
        return list.map { s ->
            if (s !in lost) return@map s
            val whole = maxOf(s.durationMs, s.segments.maxOfOrNull { it.endMs } ?: 0)
            val found = files.mapNotNull { f ->
                if (f in hidden || s.obs.any { it.file.substringBeforeLast('.') == f.substringBeforeLast('.') }) return@mapNotNull null
                val began = start(f) ?: return@mapNotNull null
                val zero = began - s.startedAt
                val long = length(f)
                val next = files.mapNotNull(::start).filter { it > began }.minOrNull()?.let { it - s.startedAt }
                val from = maxOf(0, zero)
                var to = minOf(whole, if (long != null) zero + long else next ?: whole)
                if (to - from < LEAST) return@mapNotNull null
                val said = alive[s.file].orEmpty().filter { it.first > from && it.first <= to + 30_000 }.sortedBy { it.first }
                if (long == null) {
                    // only the log can say it ran: from about when it began, for as long as it keeps saying so
                    if (said.isEmpty() || !said.first().second || said.first().first - from > NEAR) return@mapNotNull null
                    val run = said.takeWhile { it.second }
                    if (run.size < said.size) to = minOf(to, run.last().first + 30_000)
                } else if (said.isNotEmpty() && said.count { it.second } * 2 < said.size) return@mapNotNull null
                ObsSpan(f, from, to, maxOf(0, -zero))
            }
            fun shared(a: ObsSpan, b: ObsSpan) = minOf(a.toMs, b.toMs) - maxOf(a.fromMs, b.fromMs)
            val sure = found.filter { a -> found.none { it !== a && shared(a, it) > TOUCH } && s.obs.none { shared(a, it) > TOUCH } }
            if (sure.isEmpty()) return@map s
            var spans = s.obs
            for (n in sure.sortedBy { it.fromMs }) {
                // where two only touch, the earlier one keeps the moment
                val from = maxOf(n.fromMs, spans.filter { it.fromMs <= n.fromMs }.maxOfOrNull { it.toMs } ?: 0)
                val to = minOf(n.toMs, spans.filter { it.fromMs > n.fromMs }.minOfOrNull { it.fromMs } ?: n.toMs)
                if (to - from < LEAST) continue
                spans = (spans + n.copy(fromMs = from, toMs = to, fileStartMs = n.fileStartMs + from - n.fromMs)).sortedBy { it.fromMs }
                AppLog.i("rescue", "${s.file}: ${(to - from) / 1000} s of it is in the recording ${n.file}.")
            }
            s.copy(obs = spans)
        }
    }
}
