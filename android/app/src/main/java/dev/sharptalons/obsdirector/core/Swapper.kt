package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.audio.SoundCodec
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** What [Swapper] needs of the phone, so that it can be run, and stopped anywhere, in a test. */
internal interface SwapHost {
    val codec: SoundCodec
    /** the app's files */
    val dir: File
    fun syncs(): Map<String, ObsRecordingSync>
    /** recording [file]'s synced copy, if it is on the phone */
    fun copyOf(file: String): File?
    /** [file]'s sound is in its sessions: the copy goes */
    fun takeIn(file: String)
    fun freeBytes(): Long
    /** returns once working won't disturb the listening */
    fun waitForQuiet() {}
    /** whether a screen or the player is in the middle of [rec]'s times */
    fun busyWith(rec: Recording): Boolean = false
    /** working on it (0..100), or done (null): keeps the app going with the screen off */
    fun working(percent: Int?) {}
    /** recording [file]'s clips, in its times, as they were and are now */
    fun sent(file: String, was: List<Clip>, now: List<Clip>) {}
    fun switched(before: Recording, after: Recording) {}
    /** clips get their own copies afresh where theirs no longer fit */
    fun cutClips(rec: Recording) {}
    /** whether clip [c] has sound of its own, taking it from the copy first if it must */
    suspend fun soundFor(rec: Recording, c: Clip): Boolean = true
    /** a place where the app may be killed (tests) */
    fun step(name: String) {}
}

/**
 * Makes each session's new sound ([SwapPlan], [SwapSound]) and switches it in. The old sound isn't touched until the new
 * one is checked and the list naming it is on storage, and a note of what is under way is kept, so that the app closing at
 * any moment loses nothing: the next start finishes, or starts over.
 */
internal class Swapper(private val host: SwapHost) {

    @Serializable
    private data class Journal(val session: String, val file: String, val before: Recording, val projects: List<StudioProject> = emptyList())

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val journal get() = File(host.dir, "swap.json")
    /** what was tried with no result, by session: not again until something of it changes */
    private val tried = HashMap<String, Int>()

    companion object {
        /** room kept free beyond the new file */
        const val ROOM_BYTES = 200L * 1024 * 1024
        private val SWAP_NAME = Regex("^(.+)-\\d{10,}\\.m4a$")

        /** Whether [name] is a session's new sound, not one of the pieces saved while it ran. */
        fun isSwapName(name: String) = SWAP_NAME.matches(name)

        /** [before] became [after] by lining up: what was sent, asked for or made with the old times still counts. */
        fun moved(before: Recording, after: Recording, host: SwapHost) {
            for (file in (before.obsFiles() + after.obsFiles()).distinct()) {
                val pairs = listOf(
                    before.forObsFile(file).clips to after.forObsFile(file).clips,
                    ClipLists.of(listOf(before), file) to ClipLists.of(listOf(after), file),
                )
                for ((was, now) in pairs) {
                    for (c in now) was.firstOrNull { it.id == c.id }?.let { Moved.record(file, c.id, VideoQueue.cut(it), VideoQueue.cut(c)) }
                    host.sent(file, was, now)
                }
            }
        }
    }

    private fun recording(file: String) = ClipStore.recordings.value.firstOrNull { it.file == file }

    private fun say(session: String, s: SessionSwap.State?) {
        SessionSwap.state.value = if (s == null) SessionSwap.state.value - session else SessionSwap.state.value + (session to s)
    }

    /** Everything there is to do, one session after another. */
    suspend fun pass() {
        // while the list can't be trusted nothing is built from it, and nothing cleared away
        if (!ClipStore.loadedOk) return
        resume()
        for (r in ClipStore.recordings.value) {
            if (!r.session) continue
            if (SessionSwap.retries.remove(r.file)) tried.remove(r.file)
            recording(r.file)?.let { one(it) }
        }
    }

    private fun segmentsOf(r: Recording) = r.segments.map { File(ClipStore.sessionsDir, it.name) to it }.filter { it.first.isFile }

    private fun sound(r: Recording) = SwapSound(host.codec, segmentsOf(r), r.obsFiles().mapNotNull { f -> host.copyOf(f)?.let { f to it } }.toMap())

    private suspend fun one(r: Recording) {
        val syncs = host.syncs()
        fun here(s: ObsSpan) = !s.swapped && syncs[s.file].let { it != null && it.state == Sync.SYNCED && !it.takenIn } && host.copyOf(s.file) != null
        if (r.obs.none(::here)) return say(r.file, null)
        if (r.live) return say(r.file, SessionSwap.State.AfterSession)
        // one build for the whole session: wait for every recording of it that is on its way
        if (r.obs.any { syncs[it.file]?.state in listOf(Sync.WANTED, Sync.WAITING_PC, Sync.FETCHING, Sync.VERIFYING) }) return say(r.file, null)

        val sound = sound(r)
        /** what stays the phone's although its copy is here, and why */
        fun report(now: Recording) {
            val spans = now.obs.filter { here(it) && sound.has(it.fromMs, it.toMs) }
            val other = spans.filter { syncs[it.file]?.trackMatchesLive != true }.map { it.file }.distinct()
            val failed = spans.filter { it.alignFailed }.map { it.file }.distinct()
            say(r.file, when {
                failed.isNotEmpty() -> SessionSwap.State.Failed((failed + other).distinct(), "It couldn't be lined up with the phone's sound.")
                other.isNotEmpty() -> SessionSwap.State.Failed(other, "OBS's track 1 isn't the mix the phone hears.")
                else -> null
            })
        }
        fun candidate(s: ObsSpan) = here(s) && syncs[s.file]?.trackMatchesLive == true && !s.alignFailed && sound.has(s.fromMs, s.toMs)
        val wanted = r.obs.indices.filter { candidate(r.obs[it]) }
        if (wanted.isEmpty()) return report(r)
        val signature = listOf(r.obs, r.segments, wanted.map { syncs[r.obs[it].file]?.sha256 }).hashCode()
        if (tried[r.file] == signature) {
            if (SessionSwap.state.value[r.file] !is SessionSwap.State.Failed) report(r)
            return
        }

        // at most: the session, and every jump in a file's time filled in
        val longest = maxOf(r.durationMs, r.segments.maxOfOrNull { it.endMs } ?: 0) + r.obs.sortedBy { it.fromMs }.zipWithNext().sumOf { (a, b) ->
            val jump = (b.fileStartMs - a.fileStartMs) - (b.fromMs - a.fromMs)
            if (a.file == b.file && jump in SwapPlan.SMALL_JUMP_MS..SwapPlan.MOST_FILL_MS) jump else 0
        }
        val need = longest * SwapSound.BIT_RATE / 8 / 1000 + ROOM_BYTES
        val free = host.freeBytes()
        if (free < need) return say(r.file, SessionSwap.State.NoRoom((need - free + (1 shl 20) - 1) shr 20))

        say(r.file, SessionSwap.State.Working(0))
        host.working(0)
        fun progress(p: Int) { say(r.file, SessionSwap.State.Working(p)); host.working(p) }

        // line up each stretch
        host.waitForQuiet()
        val stretches = HashMap<Int, List<SwapPlan.Stretch>>()
        val short = ArrayList<Int>()
        val failed = ArrayList<ObsSpan>()
        for (i in wanted) {
            host.waitForQuiet()
            val s = r.obs[i]
            when (val got = SwapLineUp.lineUp(s.fromMs, s.toMs, sound.measuring(s, r.sessionGaps))) {
                is SwapLineUp.Result.Lined -> stretches[i] = got.stretches
                SwapLineUp.Result.TooShort -> short += i
                SwapLineUp.Result.Failed -> failed += s
            }
        }
        // a few seconds can't be measured: they take the offset of the same file next to them
        for (i in short) {
            val s = r.obs[i]
            val near = r.obs.indices.filter { r.obs[it].file == s.file && (it in stretches || r.obs[it].swapped) }.minByOrNull { kotlin.math.abs(it - i) } ?: continue
            val offset = stretches[near]?.let { if (near < i) it.last() else it.first() }?.alignMs ?: r.obs[near].alignMs ?: continue
            stretches[i] = listOf(SwapPlan.Stretch(s.fromMs, s.toMs, offset))
        }
        if (failed.isNotEmpty()) {
            ClipStore.update(r.file) { x -> x.copy(obs = x.obs.map { if (it in failed) it.copy(alignFailed = true) else it }) }
            AppLog.w("swap", "${r.file}: ${failed.size} stretch(es) couldn't be lined up; they keep the phone's sound.")
        }
        val planned = recording(r.file) ?: return say(r.file, null)
        val lengths = planned.obsFiles().mapNotNull { f -> sound.copyLength(f)?.let { f to it } }.toMap()
        val plan = SwapPlan.plan(planned, stretches, lengths)
        if (!plan.changes) {
            tried[r.file] = signature
            return report(planned)
        }
        progress(10)

        // the new sound, beside the old
        val name = "${r.file}-${System.currentTimeMillis()}.m4a"
        val part = File(ClipStore.sessionsDir, "$name.part")
        val file = File(ClipStore.sessionsDir, name)
        fun fail(why: String) {
            part.delete(); file.delete()
            tried[r.file] = listOf(planned.obs, planned.segments, wanted.map { syncs[r.obs[it].file]?.sha256 }).hashCode()
            AppLog.w("swap", "${r.file}: $why The session stays as it was.")
            say(r.file, SessionSwap.State.Failed(wanted.map { r.obs[it].file }.distinct(), why))
        }
        val delay = SwapSound.startDelay(host.codec, host.dir)
        val built = sound.build(plan, part, delay, host::waitForQuiet) { progress(10 + it * 7 / 10) }
        val envelope = built.envelope ?: return fail(built.why)
        host.step("built")
        sound.check(plan, part, envelope, host::waitForQuiet)?.let { return fail(it) }
        progress(95)
        if (!part.renameTo(file)) return fail("The new sound couldn't be written.")
        SafeWrite.sync(file)
        host.step("checked")

        // not under the feet of someone working in it
        while (recording(r.file)?.let(host::busyWith) == true) Thread.sleep(500)
        switch(planned, plan, name, envelope)
    }

    private suspend fun switch(planned: Recording, plan: SwapPlan.Plan, name: String, envelope: List<Float>) {
        val session = planned.file
        val file = File(ClipStore.sessionsDir, name)
        val now = recording(session) ?: run { file.delete(); return say(session, null) }
        StudioProjects.flush()
        val note = Journal(session, name, now.copy(envelope = emptyList()), SwapProjects.moved(StudioProjects.all(), now, plan))
        if (!SafeWrite.text(journal, json.encodeToString(note))) { file.delete(); return say(session, null) }
        host.step("noted")
        var done = false
        ClipStore.update(session) { x ->
            // clips made or trimmed meanwhile go through the map as they are now; anything of the sound itself changed, and it starts over
            if (x.live || x.obs != planned.obs || x.segments != planned.segments || x.durationMs != planned.durationMs) x
            else SwapPlan.apply(x, plan, AudioSeg(name, 0, plan.durationMs), envelope).also { done = true }
        }
        if (!done) { file.delete(); journal.delete(); return say(session, null) }
        host.step("switched")
        val list = ClipStore.ticket
        SafeWrite.flush()
        // not on storage: the old sound stays, and the next pass or start sees to the rest
        if (!ClipStore.isWritten(list)) return say(session, null)
        finish(note)
    }

    /** After a stop: finishes what was switched, and clears what wasn't. */
    private suspend fun resume() {
        val dir = ClipStore.sessionsDir
        if (journal.isFile) {
            val note = runCatching { json.decodeFromString<Journal>(journal.readText()) }.getOrNull()
            if (note == null) SafeWrite.setAside(journal).also { journal.delete() }
            else if (recording(note.session)?.segments?.any { it.name == note.file } == true) finish(note)
            else {
                File(dir, note.file).delete()
                journal.delete()
            }
        }
        // what a stop left behind half made. A new sound nothing names goes only where the session has all its own
        val recs = ClipStore.recordings.value
        val named = recs.flatMap { r -> r.audioSegments().map { it.name } }.toSet()
        for (f in dir.listFiles().orEmpty()) {
            val of = SWAP_NAME.matchEntire(f.name.removeSuffix(".part"))?.groupValues?.get(1) ?: continue
            if (f.name in named || "sessions/${f.name}" in ClipStore.keep) continue
            val r = recs.firstOrNull { it.file == of } ?: continue
            if (f.name.endsWith(".part") || r.segments.isNotEmpty() && r.segments.all { File(dir, it.name).isFile }) f.delete()
        }
    }

    /** The new sound is in the list, and the list is on storage: everything that follows from it. Safe to do twice. */
    private suspend fun finish(note: Journal) {
        val now = recording(note.session) ?: return
        moved(note.before, now, host)
        Moved.save()
        note.projects.forEach { p -> if (StudioProjects.exists(p.key)) StudioProjects.save(p) }
        StudioProjects.flush()
        host.switched(note.before, now)
        host.step("followed")
        // the old pieces, unless anything still names one
        val named = ClipStore.recordings.value.flatMap { r -> r.audioSegments().map { it.name } }.toSet()
        for (s in note.before.segments) if (s.name !in named) File(ClipStore.sessionsDir, s.name).delete()
        host.step("cleared")
        host.cutClips(now)
        release(now.obsFiles())
        journal.delete()
        say(note.session, null)
        AppLog.i("swap", "${note.session} has OBS's sound now (${now.durationMs / 1000} s).")
        // anything that stayed the phone's is said
        val left = now.obs.filter { !it.swapped && it.alignFailed }.map { it.file }.distinct()
        if (left.isNotEmpty()) say(note.session, SessionSwap.State.Failed(left, "It couldn't be lined up with the phone's sound."))
    }

    /** Lets go of the downloaded copies of [files] once no session needs them any more. */
    private suspend fun release(files: List<String>) {
        for (file in files) {
            val s = host.syncs()[file] ?: continue
            if (s.state != Sync.SYNCED || s.takenIn) continue
            val recs = ClipStore.recordings.value
            if (recs.any { !it.session && it.file == file }) continue
            val parts = recs.flatMap { r -> r.obs.filter { it.file == file }.map { r to it } }
            if (parts.none { it.second.swapped }) continue
            // a part still to be swapped: it has the phone's sound, and is long enough to line up
            if (parts.any { (r, p) -> !p.swapped && (r.live || p.toMs - p.fromMs >= SwapLineUp.SHORTEST_MS && sound(r).has(p.fromMs, p.toMs)) }) continue
            // a clip with no sound of its own takes it from the copy first
            val silent = parts.map { it.first }.distinct().flatMap { r -> r.clips.filter { r.partIn(file, it) != null && segmentsOf(r).isEmpty() }.map { r to it } }
            if (silent.any { (r, c) -> !host.soundFor(r, c) }) continue
            host.takeIn(file)
        }
    }
}
