package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.ui.failure

/** One message: the failed [jobs] it tells of, and the [tag] it can be taken away by. */
data class FailedNotice(val tag: String, val jobs: List<VideoJob>)

/** What one look at the PC's jobs gives: at most one new message, and the tags of the old ones to take away. */
data class FailedLook(val say: FailedNotice?, val takeAway: Set<String>)

/** A made video deleted or moved on the PC since (reason "video") is no news: its clip's page says it. */
private val VideoJob.failed get() = state == "failed" || state == "missing" && reason != "video"
private const val KEPT = 500

/**
 * "Video didn't work": who hears of which failed video, once. [saved] is [known] as it was kept, or null the first time:
 * then the failures already in the PC's list are old news.
 */
class FailedVideos(saved: Map<String, String>?) {
    /** every failed job already dealt with -> the tag of its message, "" when it has none up; null until the first list */
    var known: Map<String, String>? = saved
        private set

    /** The PC's whole list. [me] is this phone's name, as the jobs' `by` has it. */
    fun look(jobs: List<VideoJob>, me: String, controller: Boolean): FailedLook {
        val first = known == null
        val now = LinkedHashMap(known.orEmpty())
        val away = HashSet<String>()
        jobs.forEach { if (!it.failed) forget(now, it.id, away) }
        val own = jobs.filter { it.kind.isEmpty() }
        // the video each clip's page shows ([Booth.latestVideos])
        val shown = own.filter { it.state != "cancelled" }.groupBy { it.file to it.clipId }.values.map { c -> c.maxBy { it.created }.id }.toSet()
        val failed = own.filter { it.failed }
        failed.filter { it.id !in shown }.forEach { j -> now[j.id]?.takeIf { it.isNotEmpty() }?.let { away += it } }
        val fresh = failed.filter { it.id !in now }
        fresh.forEach { now[it.id] = "" }
        val tell = if (first) emptyList() else fresh.filter { it.id in shown && (controller || it.by == me) }.sortedBy { it.created }
        val say = if (tell.isEmpty()) null else FailedNotice(tell.joinToString("+") { it.id }, tell)
        takeDown(now, away)
        say?.jobs?.forEach { now[it.id] = say.tag }
        // a job gone from the list stays known (another PC's list, or an empty one, must not bring old news), up to a point
        if (now.size > KEPT) {
            val here = jobs.map { it.id }.toSet()
            now.keys.filter { it !in here }.take(now.size - KEPT).forEach { forget(now, it, away) }
        }
        known = now
        return FailedLook(say, away)
    }

    /** One job by itself, from an answer of the PC: in another state it is forgotten. Gives the tags to take away. */
    fun seen(job: VideoJob): Set<String> {
        if (job.failed || known?.containsKey(job.id) != true) return emptySet()
        val now = LinkedHashMap(known.orEmpty())
        val away = HashSet<String>()
        forget(now, job.id, away)
        takeDown(now, away)
        known = now
        return away
    }

    private fun forget(now: MutableMap<String, String>, id: String, away: MutableSet<String>) {
        now.remove(id)?.takeIf { it.isNotEmpty() }?.let { away += it }
    }

    /** a message taken away is no longer up for any of its jobs */
    private fun takeDown(now: MutableMap<String, String>, away: Set<String>) =
        now.entries.forEach { if (it.value in away) it.setValue("") }
}

/** A message's words, and where its tap goes (a Recordings link). */
data class FailedMessage(val title: String, val text: String, val open: String)

/**
 * For one video, the sentence its clip's page shows ([startMs]: where the clip begins, as the page has it), and its clip's
 * info; [stillDownloads] when the clip has Download when ready. For several, their names and Recordings itself.
 */
internal fun failedMessage(n: FailedNotice, startMs: Long, stillDownloads: Boolean, ownNumber: (VideoJob) -> Int = { 0 }): FailedMessage {
    fun name(j: VideoJob) = videoName(j, ownNumber(j))
    val j = n.jobs.singleOrNull() ?: return FailedMessage("${n.jobs.size} videos didn't work", n.jobs.joinToString { name(it) }, "")
    val why = failure(j.error, j.errorCode, j.state == "missing", startMs).line
    return FailedMessage("Video didn't work: ${name(j)}", // with nothing captured there is nothing to extract again
        if (stillDownloads && j.errorCode != "nothing_captured") "$why It still downloads if you extract it again." else why,
        "${j.file}|${j.clipId}|info")
}

/** A video's clip in a message's title; [ownNumber] is this phone's own number for it, 0 when it has none. */
fun videoName(j: VideoJob, ownNumber: Int): String = j.title.ifBlank {
    // the PC numbers only the clips on the booth list
    val n = if (j.n > 0) j.n else ownNumber
    if (n > 0) "Clip $n" else "A clip"
}

fun ownNumber(recs: List<Recording>, clipId: String): Int = recs.firstNotNullOfOrNull { r -> r.clips.firstOrNull { it.id == clipId } }?.number ?: 0
