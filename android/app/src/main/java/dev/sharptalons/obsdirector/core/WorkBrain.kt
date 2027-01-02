package dev.sharptalons.obsdirector.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * What the Queue page decides, apart from what touches the app ([Work]): what is kept, what is tried again by itself,
 * what is hidden, and how long work takes. Given everything it needs, so it can be tested.
 */
class WorkBrain(private val store: Store) {
    /** What is kept over a restart. [write] has it on disk when it returns. */
    interface Store {
        fun read(): String?
        fun write(text: String)
        /** the measured speeds of a kind of work, as they were kept */
        fun speeds(kind: String): String
        fun keepSpeeds(kind: String, text: String)
    }

    @Serializable
    private data class Kept(val past: List<WorkQueue.Past> = emptyList(), val failed: List<WorkQueue.Past> = emptyList(), val tried: List<String> = emptyList(),
                            /** id -> which failure of it was dismissed */
                            val dismissed: Map<String, String> = emptyMap())

    /** What the page shows, and what is to be tried again now. */
    data class Out(val tasks: List<Task>, val again: List<Task>)

    private val json = Json { ignoreUnknownKeys = true }
    private var kept = runCatching { store.read()?.let { json.decodeFromString<Kept>(it) } }.getOrNull() ?: Kept()
    private var written = kept
    /** failures from before the app was last closed, which nothing else remembers */
    private var remembered = kept.failed
    private var before: WorkInput? = null
    private var lastJobs = listOf<VideoJob>()
    private var lastAt = 0L
    /** id -> since when it has been seen working from its start, and how much work it is */
    private val since = HashMap<String, Pair<Long, Task>>()

    /** The saves of OBS sound that were going at the last look. */
    @Synchronized
    fun saving(): Set<String> = before?.aac?.keys.orEmpty()

    /**
     * One look at everything. [asOf] says a time as "10:42". [looked]: someone has the page in front of them, so time left
     * is worked out too.
     */
    @Synchronized
    fun look(from: WorkInput, online: Boolean, unmetered: Boolean, looked: Boolean = true, asOf: (Long) -> String = { "" }): Out {
        val now = from.now
        if (from.connected) { lastJobs = from.jobs; lastAt = now }
        var i = from.copy(jobs = if (from.connected) from.jobs else lastJobs, asOf = if (lastAt > 0) asOf(lastAt) else "", tried = kept.tried.toSet())
        val done = before?.let { WorkQueue.finished(it, i) }.orEmpty()
        before = i
        val ended = done.map { it.id }.toSet()
        val succeeded = done.filter { it.state == WorkState.DONE.name }.map { it.id }.toSet()
        for (id in succeeded) since.remove(id)?.let { (at, t) -> learn(t, (now - at) / 1000.0) }
        // it went well: a failure after this is a new one
        if (succeeded.isNotEmpty()) kept = kept.copy(tried = kept.tried - succeeded, dismissed = kept.dismissed - succeeded)
        // a passing failure whose cause has ended: once, and never one the person has dismissed
        val failures = WorkQueue.failures(i)
        val dismissed = failures.filter { kept.dismissed[it.id] == signature(it) }.map { it.id }.toSet()
        val again = WorkQueue.retries(failures, kept.tried.toSet() + dismissed, i.connected, online, unmetered)
        if (again.isNotEmpty()) kept = kept.copy(tried = (kept.tried + again.map { it.id }).takeLast(MOST))
        // (a dismissed one stays as the failure it was, not one waiting to be tried)
        i = i.copy(tried = kept.tried.toSet() + dismissed)
        i = i.copy(captioned = (done + kept.past).filter { it.state == WorkState.DONE.name && it.id.startsWith("cap:") }.map { it.clipId }.toSet())
        var tasks = WorkQueue.tasks(i)
        // speeds: only of what was seen working from its start
        val working = tasks.filter { it.state == WorkState.WORKING }
        for (t in working) if (t.id !in since && (t.percent ?: 0) <= 5) since[t.id] = now to t
        since.keys.retainAll(working.map { it.id }.toSet() + ended)
        if (looked) {
            val speeds = HashMap<WorkKind, Double?>()
            tasks = tasks.map { t -> t.copy(left = t.left ?: WorkQueue.left(t, speeds.getOrPut(t.kind) { WorkQueue.speed(samples(t.kind)) })) }
        }

        val live = tasks.map { it.id }.toSet()
        remembered = remembered.filter { it.id !in live && it.id !in ended && now - it.at < DAY_MS && it.clipId !in i.deleted }
        val failed = tasks.filter { it.state == WorkState.NEEDS_YOU && it.kind in LOST_AT_RESTART }
            .map { t -> kept.failed.firstOrNull { it.id == t.id && it.why == t.why && it.stamp == t.stamp } ?: WorkQueue.past(t, t.why, now, WorkState.NEEDS_YOU) }
        kept = kept.copy(past = WorkQueue.keep(kept.past.filter { it.state == WorkState.DONE.name || it.id !in live }, done, now),
            failed = WorkQueue.keep(remembered, failed, now))

        val lines = (remembered + kept.past).filter { it.id !in live || it.state == WorkState.DONE.name }.mapNotNull { p ->
            WorkQueue.task(p)?.let { t ->
                when (t.state) {
                    // a line from before is not the task that may be under way again
                    WorkState.DONE -> t.copy(id = "done:${t.id}")
                    WorkState.STOPPED -> t.copy(action = WorkKey.DO_IT)
                    else -> t.copy(action = WorkKey.TRY_AGAIN)
                }
            }
        }
        val shown = unhidden(tasks + lines)
        save()
        return Out(shown, again)
    }

    /** What was dismissed stays away, until that work is tried anew or fails anew. */
    private fun unhidden(tasks: List<Task>): List<Task> {
        if (kept.dismissed.isEmpty()) return tasks
        val anew = HashSet<String>()
        val shown = tasks.filter { t ->
            val hid = kept.dismissed[t.id] ?: return@filter true
            if (dismissable(t) && signature(t) == hid) false else { anew += t.id; true }
        }
        if (anew.isNotEmpty()) kept = kept.copy(dismissed = kept.dismissed - anew)
        return shown
    }

    /** Dismiss: these rows go from this phone's page, and nothing else changes. Gives back the Undo. */
    @Synchronized
    fun dismiss(tasks: List<Task>): () -> Unit {
        val hid = tasks.filter(::dismissable).associate { it.id to signature(it) }
        kept = kept.copy(dismissed = (kept.dismissed + hid).entries.toList().takeLast(MOST_DISMISSED).associate { it.key to it.value })
        save()
        return { synchronized(this) { kept = kept.copy(dismissed = kept.dismissed - hid.keys); save() } }
    }

    /** "Try again" or "Do it" was pressed: a new try, with its own one retry. */
    @Synchronized
    fun pressedAgain(id: String) {
        drop(id)
        kept = kept.copy(tried = kept.tried - id, dismissed = kept.dismissed - id)
        save()
    }

    /** Cancel: it isn't to be tried again by itself. */
    @Synchronized
    fun cancelled(id: String) {
        drop(id)
        kept = kept.copy(tried = (kept.tried - id + id).takeLast(MOST))
        save()
    }

    private fun drop(id: String) {
        remembered = remembered.filter { it.id != id }
        kept = kept.copy(past = kept.past.filter { it.id != id || it.state == WorkState.DONE.name }, failed = kept.failed.filter { it.id != id })
    }

    /** "Clear": the finished lines go. */
    @Synchronized
    fun clearDone() {
        kept = kept.copy(past = kept.past.filter { it.state != WorkState.DONE.name })
        save()
    }

    private fun save() {
        if (kept == written) return
        written = kept
        store.write(json.encodeToString(Kept.serializer(), kept))
    }

    private fun samples(kind: WorkKind): List<Double> = store.speeds(kind.name).split(',').mapNotNull { it.toDoubleOrNull() }

    private fun learn(t: Task, took: Double) {
        store.keepSpeeds(t.kind.name, WorkQueue.measured(samples(t.kind), t.kind, t.units, took).joinToString(","))
    }

    companion object {
        private const val DAY_MS = 24 * 60 * 60_000L
        private const val MOST = 100
        private const val MOST_DISMISSED = 300
        private val LOST_AT_RESTART = setOf(WorkKind.CAPTIONS, WorkKind.SEND, WorkKind.SAVE)

        fun dismissable(t: Task) = t.state == WorkState.NEEDS_YOU || t.state == WorkState.STOPPED

        /** Which failure of a task a row is: when it happened where that is known, else what it says. */
        private fun signature(t: Task) = if (t.stamp > 0) "s${t.stamp}" else "w" + t.why.removePrefix("$TRIED · ")
    }
}
