package dev.sharptalons.obsdirector.core

/** What a recording's clip list is made of, and how one is told from the one the PC already has. */
object ClipLists {
    /** OBS recording [file]'s clips (or their parts) in its own times, from every session that overlaps it, in time order. */
    fun of(recs: List<Recording>, file: String): List<Clip> = recs.flatMap { r ->
        if (file in r.obsFiles()) r.forObsFile(file).clips.map { c -> withGaps(r, file, c) } else emptyList()
    }.sortedBy { it.startMs }

    /** [c], in [file]'s times, with what the session doesn't hold of the file inside it cut out: not one unbroken range. */
    private fun withGaps(r: Recording, file: String, c: Clip): Clip {
        val own = r.clips.firstOrNull { it.id == c.id } ?: return c
        val parts = r.obsSpans().filter { it.file == file }.mapNotNull { s ->
            val a = maxOf(own.startMs, s.fromMs); val b = minOf(own.endMs, s.toMs)
            if (b > a) (s.obsStartMs + a - s.fromMs).coerceAtLeast(0) to (s.obsStartMs + b - s.fromMs).coerceAtLeast(0) else null
        }.sortedBy { it.first }
        var end = parts.firstOrNull()?.second ?: return c
        val gaps = ArrayList<Skip>()
        for ((a, b) in parts.drop(1)) { if (a > end) gaps += Skip(end, a); end = maxOf(end, b) }
        return if (gaps.isEmpty()) c else c.copy(skips = c.skips + gaps)
    }

    /** Each OBS recording with clips, and its clips. */
    fun byFile(recs: List<Recording>): Map<String, List<Clip>> = recs.flatMap { it.obsFiles() }.distinct().associateWith { of(recs, it) }.filterValues { it.isNotEmpty() }

    /** How long OBS recording [file] is, as far as the sessions saw it. */
    fun length(recs: List<Recording>, file: String): Long = recs.flatMap { r ->
        r.obsSpans().filter { it.file == file }.map { s -> s.obsStartMs + (minOf(s.toMs, maxOf(r.durationMs, s.fromMs)) - s.fromMs) }
    }.maxOrNull() ?: 0

    /** Everything about a clip that is in the list: its times, title, tags and cut-outs. */
    fun signature(c: Clip): String = "${c.startMs},${c.endMs}," + c.cleanSkips().joinToString("") { "${it.fromMs}-${it.toMs}," } +
        "|${c.number}|${c.label.trim()}|${c.tags.joinToString(",")}"

    /** Whether two [signature]s differ only in times, each by no more than lining up moves them ([Moved]). */
    fun nearly(a: String, b: String): Boolean = a.substringAfter('|') == b.substringAfter('|') && Moved.near(a.substringBefore('|'), b.substringBefore('|'))

    fun signatures(clips: List<Clip>): Map<String, String> = clips.associate { it.id to signature(it) }

    /**
     * How many clips differ between the list now and the one that was sent: added, deleted, or changed. A note made before
     * each clip was kept ([sigs] empty) only tells which were there ([ids]).
     */
    fun changes(now: Map<String, String>, sigs: Map<String, String>, ids: List<String>): Int {
        val had = if (sigs.isNotEmpty()) sigs.keys else ids.toSet()
        val changed = if (sigs.isEmpty()) 0 else now.count { (id, sig) -> id in had && sigs[id] != sig }
        return (now.keys - had).size + (had - now.keys).size + changed
    }

    /** Whether the PC can take these files: its limits on each and on one message. */
    fun fits(files: Map<String, String>): Boolean {
        var all = 0L
        for ((kind, text) in files) {
            val n = text.toByteArray().size.toLong()
            if (n > (if (kind == "edl" || kind == "csv") 1L else 4L) * 1024 * 1024) return false
            all += n
        }
        return all <= 11L * 1024 * 1024
    }

    /** Why a list didn't go, in plain words. */
    fun why(error: String, controller: Boolean): String = when (error) {
        "too_large" -> "The clip list is too large to send."
        "not_controller" -> Director.NOT_CONTROLLER_CLIP_LIST
        "no_controller" -> "Nobody can send clip lists until the booth chooses a controller."
        "not_allowed" -> "The booth hasn't let this phone send clip lists."
        "unknown_recording" -> if (controller) "The PC doesn't know this recording, so it can't save the clip list beside it." else "The PC doesn't know this recording."
        "timeout", "disconnected", "not_connected" -> "The PC didn't answer."
        else -> "Couldn't send the clip list."
    }
}
