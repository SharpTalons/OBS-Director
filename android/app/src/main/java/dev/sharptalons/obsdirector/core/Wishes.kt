package dev.sharptalons.obsdirector.core

/** The rules of "Download when ready": which job a wish takes, and when a wish has nothing left to be for. */
object Wishes {
    /** any job will do: nothing is known of the clip it was asked for */
    const val ANY = "*"

    enum class Next { WAIT, FETCH, DROP, FAILED, CHANGED }

    /**
     * What [w] does now. [mineNow]: the cut of this phone's own clip as it stands (null: the phone hasn't got it); [jobs]:
     * the PC's list. Only a job of the cut asked for counts.
     */
    fun next(w: PhoneVideos.Wanted, mineNow: String?, jobs: List<VideoJob>): Pair<Next, VideoJob?> {
        if (w.mine.isNotEmpty() && mineNow != null && mineNow != w.mine) return Next.CHANGED to null
        val job = jobs.filter { it.file == w.obsFile && it.clipId == w.clipId && it.kind.isEmpty() && (w.cut == ANY || VideoQueue.sameCut(it, w.cut)) }
            .maxByOrNull { it.created } ?: return Next.WAIT to null
        return when {
            job.state == "cancelled" -> Next.DROP
            job.state == "failed" || job.state == "missing" -> Next.FAILED
            job.done -> Next.FETCH
            else -> Next.WAIT
        } to job
    }

    /**
     * [w] against this phone's clip ([mine], null: it has none): the wish to keep, or null when its clip was deleted. A wish
     * saved before the cut was kept takes the clip's present one.
     */
    fun check(w: PhoneVideos.Wanted, mine: Clip?): PhoneVideos.Wanted? = when {
        mine == null -> w.takeIf { it.cut.isNotEmpty() && it.mine.isEmpty() }
        w.cut.isEmpty() -> VideoQueue.cut(mine).let { w.copy(cut = it, mine = it) }
        else -> w
    }
}
