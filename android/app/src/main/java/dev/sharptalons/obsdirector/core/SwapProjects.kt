package dev.sharptalons.obsdirector.core

/**
 * Clip Studio's sound projects keep session times (the clip as they know it, and their parts of its sound): these move them
 * with a session's new sound. A video project counts in its video's and recording's own times, and stays.
 */
internal object SwapProjects {
    /** Those of [all] that [plan] changes, as they are afterwards. */
    fun moved(all: List<StudioProject>, r: Recording, plan: SwapPlan.Plan): List<StudioProject> = all
        .filter { (it.kind == StudioProject.SOUND || it.soundBased) && (it.key.startsWith("${r.file}|") || it.clip.startsWith("${r.file}|")) }
        .mapNotNull { p -> moved(p, plan).takeIf { it != p } }

    fun moved(p: StudioProject, plan: SwapPlan.Plan): StudioProject {
        // where in the project's time minutes come into a part, and how many
        val added = ArrayList<Pair<Long, Long>>()
        var at = 0L
        val parts = p.parts.map { part ->
            if (part.path.isNotEmpty() || part.src.isNotEmpty()) return@map part.also { at += it.lengthMs }
            val from = plan.start(part.fromMs); val to = plan.end(part.toMs)
            for (f in plan.fills) if (f.fromMs > part.fromMs && f.toMs < part.toMs) added += at + (f.fromMs - part.fromMs) to f.added
            at += part.lengthMs
            part.copy(fromMs = from, toMs = to, fileMs = if (part.fileMs >= 0) from + (part.fileMs - part.fromMs) else part.fileMs)
        }
        // what is laid over the picture stays with its moments
        fun later(t: Long, start: Boolean) = t + added.sumOf { (a, n) -> if (t > a || start && t == a) n else 0L }
        // unlinked sounds of the clip's own recording move with it too
        fun on(s: SoundPart) = if (s.path.isNotEmpty() || s.src.isNotEmpty()) s else plan.start(s.fromMs).let { from ->
            s.copy(fromMs = from, toMs = plan.end(s.toMs), fileMs = if (s.fileMs >= 0) from + (s.fileMs - s.fromMs) else s.fileMs,
                ofFrom = if (s.ofFrom >= 0) plan.start(s.ofFrom) else -1, ofTo = if (s.ofFrom >= 0) plan.end(s.ofTo) else -1, atMs = later(s.atMs, true))
        }
        return p.copy(
            freed = p.freed.map(::on), links = p.links.map { l -> l.copy(held = l.held.map(::on)) },
            clipStart = plan.start(p.clipStart), clipEnd = plan.end(p.clipEnd),
            clipSkips = p.clipSkips.map { Skip(plan.start(it.fromMs), plan.end(it.toMs)) },
            parts = parts,
            words = p.words.map { it.copy(fromMs = later(it.fromMs, true), toMs = later(it.toMs, false)) },
            photos = p.photos.map { it.copy(fromMs = later(it.fromMs, true), toMs = later(it.toMs, false)) },
            playheadMs = later(p.playheadMs, false),
        )
    }
}
