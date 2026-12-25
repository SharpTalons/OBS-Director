package dev.sharptalons.obsdirector.core

import java.security.MessageDigest

/**
 * The PC's video queue, as this phone reads it from the job list. The PC app takes one job at a time: those it was given an
 * order for first, then the oldest; it passes over paused ones, and "after the service" ones while OBS records or streams
 * (clip-cutter/cutter-engine.cpp, CutterEngine::jobs and tick). Kept apart from the screen so it can be tested.
 */
object VideoQueue {
    private val WORKING = setOf("cutting", "checking")
    /** the states in which a job stands for its video: asking again would make it twice */
    private val ACTIVE = WORKING + setOf("waiting", "paused")

    fun running(j: VideoJob) = j.state in WORKING
    fun active(j: VideoJob) = j.state in ACTIVE
    /** Whether the PC has begun on it: its "when" can't be changed any more. */
    fun started(j: VideoJob) = running(j) || j.progress > 0

    /** The job that stands for clip [clipId] of [file] cut as it is now ([cut]): waiting, paused or being made. */
    fun active(jobs: List<VideoJob>, file: String, clipId: String, cut: String): VideoJob? =
        jobs.filter { it.file == file && it.clipId == clipId && it.kind.isEmpty() && active(it) && sameCut(it, cut) }.maxByOrNull { it.created }

    /** The videos asked for and still to come, the one being made first, then in the order the PC takes them. */
    fun inOrder(jobs: List<VideoJob>): List<VideoJob> = jobs.filter { active(it) }
        .sortedWith(compareBy({ !running(it) }, { it.order ?: Int.MAX_VALUE }, { it.created }))

    /** How many go before [job] (being made, or waiting and taken earlier); [live]: OBS records or streams. */
    fun ahead(job: VideoJob, jobs: List<VideoJob>, live: Boolean): Int = inOrder(jobs).takeWhile { it.id != job.id }
        .count { running(it) || (it.state == "waiting" && !(live && it.whenToMake == "after")) }

    /** "next" for the first in line, else its place: "3rd". */
    fun place(ahead: Int): String {
        if (ahead <= 1) return "next"
        val n = ahead + 1
        val end = if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
        return "$n$end"
    }

    /** A waiting video's words. [held]: the PC app is paused. */
    fun words(job: VideoJob, jobs: List<VideoJob>, live: Boolean, held: Boolean): String = "In the queue · " + when {
        job.state == "paused" || held -> "paused"
        noSpace(job) -> "waiting for space"
        live && job.whenToMake == "after" -> "after the service"
        else -> place(ahead(job, jobs, live))
    }

    /** Whether it waits for room on the PC's drive (it carries on by itself). */
    fun noSpace(j: VideoJob) = j.state == "waiting" && j.errorCode == "disk_full"

    /** "1 extracting 45% · 2 waiting" for the clips' videos, or null when none is to come. */
    fun summary(jobs: List<VideoJob>): String? {
        val (making, waiting) = jobs.filter { it.kind.isEmpty() && active(it) }.partition { running(it) }
        return listOfNotNull(
            making.firstOrNull()?.let { "${making.size} extracting ${(it.progress.coerceIn(0.0, 1.0) * 100).toInt()}%" },
            if (waiting.isNotEmpty()) "${waiting.size} waiting" else null,
        ).joinToString(" · ").ifEmpty { null }
    }

    /** What of a clip a video is cut by: its start, end and cut-outs, as the plugin writes them into a job's signature. */
    fun cut(c: Clip): String = "${c.startMs},${c.endMs}," + c.cleanSkips().joinToString("") { "${it.fromMs}-${it.toMs}," }

    private fun print(cut: String, title: String): String =
        java.security.MessageDigest.getInstance("SHA-1").digest((cut + title.trim().take(200)).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(12)

    /** The clip's fingerprint as the plugin works it out (BoothLists::signature) for a clip in file times. */
    fun signature(c: Clip): String = print(cut(c), c.note)

    /** The same, from a cut and a title. */
    fun signature(cut: String, title: String): String = print(cut, title)

    /**
     * Whether [job] was made of the cut [cut], whatever the clip was called then: its signature is that cut with the job's own
     * title. A PC that gives no signature is taken at its word.
     */
    fun sameCut(job: VideoJob, cut: String): Boolean = job.sig.isEmpty() || job.sig == print(cut, job.title)
}
