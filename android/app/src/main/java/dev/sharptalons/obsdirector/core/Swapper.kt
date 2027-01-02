package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.audio.SoundCodec
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** What [Swapper] needs of the phone, so that it can be run, and stopped anywhere, in a test. */
internal interface SwapHost {
    val codec: SoundCodec
    /** the app's version: a build that failed under another one is tried again */
    val version: String get() = ""
    /** the app's files */
    val dir: File
    fun syncs(): Map<String, ObsRecordingSync>
    /** recording [file]'s synced copy, if it is on the phone */
    fun copyOf(file: String): File?
    /** [file]'s sound is in its sessions: the copy goes */
    fun takeIn(file: String)
    fun freeBytes(): Long
    /** whether working now won't disturb the listening */
    fun mayWork(): Boolean = true
    /** waits [ms] */
    fun pause(ms: Long) = Thread.sleep(ms)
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

    /**
     * The note of one session's switch: what it was [before], the Clip Studio projects to be [moving] and by which [fills],
     * and on how many passes finishing it has failed.
     */
    @Serializable
    private data class Journal(val session: String, val file: String, val before: Recording, val fills: List<SwapPlan.Fill> = emptyList(),
                               val moving: List<String> = emptyList(), val failures: Int = 0)

    /** A build that failed: kept on disk, as making it again takes long and would most likely end the same way. */
    @Serializable
    private data class Broke(val version: String, val signature: Int, val files: List<String>, val why: String)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private fun journal(session: String) = File(host.dir, "swap-note-$session.json")
    private fun journals() = host.dir.listFiles().orEmpty().filter { it.name.startsWith("swap-note-") && it.name.endsWith(".json") }
    private fun read(note: File) = runCatching { json.decodeFromString<Journal>(note.readText()) }.getOrNull()
    private val brokenFile get() = File(host.dir, "swap-failed.json")
    /** what would have changed nothing, by session: not looked at again until something of it changes */
    private val tried = HashMap<String, Int>()
    private val broken: HashMap<String, Broke> by lazy {
        HashMap(runCatching { json.decodeFromString<Map<String, Broke>>(brokenFile.readText()) }.getOrDefault(emptyMap()))
    }
    /** what the notification last showed */
    private var percent = 0

    companion object {
        /** room kept free beyond the new file */
        const val ROOM_BYTES = 200L * 1024 * 1024
        /** passes a note may fail to be finished on before it is put aside */
        const val MOST_FINISHES = 5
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
        if (!resume()) return
        for (r in ClipStore.recordings.value) {
            // a session whose switch is still being finished waits for that
            if (!r.session || journal(r.file).isFile) continue
            if (SessionSwap.retries.remove(r.file)) {
                tried.remove(r.file)
                if (broken.remove(r.file) != null) keepBroken()
            }
            // one session's fault is not the others'
            try {
                recording(r.file)?.let { one(it) }
            } catch (e: Exception) {
                crashed(r.file, e)
            } catch (e: OutOfMemoryError) {
                crashed(r.file, e)
            }
            // the list naming a new sound isn't on storage: no other is started
            if (journal(r.file).isFile && !ClipStore.isWritten()) break
        }
    }

    private fun here(s: ObsSpan, syncs: Map<String, ObsRecordingSync>) =
        !s.swapped && syncs[s.file].let { it != null && it.state == Sync.SYNCED && !it.takenIn } && host.copyOf(s.file) != null

    /** The stretches of [r] to be built in now, by their place in [Recording.obs]. */
    private fun wanted(r: Recording, syncs: Map<String, ObsRecordingSync>, sound: SwapSound): List<Int> = r.obs.indices.filter {
        val s = r.obs[it]
        here(s, syncs) && syncs[s.file]?.trackMatchesLive == true && !s.alignFailed && sound.has(s.fromMs, s.toMs)
    }

    /** All that a build of [r] is made from: the same means it would come out the same. */
    private fun signature(r: Recording, syncs: Map<String, ObsRecordingSync>, wanted: List<Int>) =
        listOf(r.obs, r.segments, wanted.map { syncs[r.obs[it].file]?.sha256 }).hashCode()

    private fun keepBroken() {
        SafeWrite.text(brokenFile, json.encodeToString<Map<String, Broke>>(broken))
    }

    /** The build of [r] failed: said, and not tried again until something changes or the person asks. */
    private fun failed(r: Recording, why: String) {
        val syncs = host.syncs()
        val wanted = wanted(r, syncs, sound(r))
        val files = wanted.map { r.obs[it].file }.distinct()
        broken[r.file] = Broke(host.version, signature(r, syncs, wanted), files, why)
        keepBroken()
        say(r.file, SessionSwap.State.Failed(files, why))
    }

    private fun crashed(session: String, e: Throwable) {
        AppLog.e("swap", "$session: making its new sound failed.\n" + e.stackTraceToString().trimEnd())
        val r = recording(session) ?: return say(session, null)
        // after the switch it has its new sound: nothing failed to be built, and the note is finished on a later pass
        read(journal(session))?.let { note ->
            if (r.segments.any { it.name == note.file }) {
                keepNote(note.copy(failures = note.failures + 1))
                return say(session, null)
            }
        }
        ClipStore.sessionsDir.listFiles().orEmpty().filter { it.name.startsWith("$session-") && it.name.endsWith(".part") }.forEach { it.delete() }
        failed(r, if (e is OutOfMemoryError) "This phone ran out of memory." else "Something went wrong while making the new sound.")
    }

    /**
     * Waits while [busy]. A wait of more than a minute lets the notification and the wake lock go; they are taken again when
     * the work goes on.
     */
    private fun waitWhile(every: Long, busy: () -> Boolean) {
        var waited = 0L
        var letGo = false
        while (busy()) {
            host.pause(every)
            waited += every
            if (!letGo && waited > 60_000) { host.working(null); letGo = true }
        }
        if (letGo) host.working(percent)
    }

    /** Returns once working won't disturb the listening. */
    private fun waitForQuiet() = waitWhile(2_000) { !host.mayWork() }

    private fun segmentsOf(r: Recording) = r.segments.map { File(ClipStore.sessionsDir, it.name) to it }.filter { it.first.isFile }

    private fun sound(r: Recording) = SwapSound(host.codec, segmentsOf(r), r.obsFiles().mapNotNull { f -> host.copyOf(f)?.let { f to it } }.toMap())

    private suspend fun one(r: Recording) {
        val syncs = host.syncs()
        if (r.obs.none { here(it, syncs) }) return say(r.file, null)
        if (r.live) return say(r.file, SessionSwap.State.AfterSession)
        // one build for the whole session: wait for every recording of it that is on its way
        if (r.obs.any { syncs[it.file]?.state in listOf(Sync.WANTED, Sync.WAITING_PC, Sync.FETCHING, Sync.VERIFYING) }) return say(r.file, null)

        val sound = sound(r)
        /** what stays the phone's although its copy is here, and why */
        fun report(now: Recording) {
            val spans = now.obs.filter { here(it, syncs) && sound.has(it.fromMs, it.toMs) }
            val other = spans.filter { syncs[it.file]?.trackMatchesLive != true }.map { it.file }.distinct()
            val failed = spans.filter { it.alignFailed }.map { it.file }.distinct()
            say(r.file, when {
                failed.isNotEmpty() -> SessionSwap.State.Failed((failed + other).distinct(), "It couldn't be lined up with the phone's sound.")
                other.isNotEmpty() -> SessionSwap.State.Failed(other, "OBS's track 1 isn't the mix the phone hears.")
                else -> null
            })
        }
        val wanted = wanted(r, syncs, sound)
        if (wanted.isEmpty()) return report(r)
        val signature = signature(r, syncs, wanted)
        broken[r.file]?.let { b ->
            if (b.version == host.version && b.signature == signature) return say(r.file, SessionSwap.State.Failed(b.files, b.why))
        }
        if (tried[r.file] == signature) {
            if (SessionSwap.state.value[r.file] !is SessionSwap.State.Failed) report(r)
            return
        }

        // at most: the session, and every jump in a file's time filled in
        val longest = maxOf(r.durationMs, r.segments.maxOfOrNull { it.endMs } ?: 0) + r.obs.sortedBy { it.fromMs }.zipWithNext().sumOf { (a, b) ->
            val jump = (b.fileStartMs - a.fileStartMs) - (b.fromMs - a.fromMs)
            if (a.file == b.file && jump > SwapPlan.SMALL_JUMP_MS) jump else 0
        }
        val need = longest * SwapSound.BIT_RATE / 8 / 1000 + ROOM_BYTES
        val free = host.freeBytes()
        if (free < need) return say(r.file, SessionSwap.State.NoRoom((need - free + (1 shl 20) - 1) shr 20))

        percent = 0
        say(r.file, SessionSwap.State.Working(0))
        host.working(0)
        fun progress(p: Int) { percent = p; say(r.file, SessionSwap.State.Working(p)); host.working(p) }

        // line up each stretch
        waitForQuiet()
        val stretches = HashMap<Int, List<SwapPlan.Stretch>>()
        val short = ArrayList<Int>()
        val failed = ArrayList<ObsSpan>()
        for (i in wanted) {
            waitForQuiet()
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
        val plan = SwapPlan.plan(planned, stretches, lengths).let { p ->
            // what was let go at the ends isn't written back as silence (whole tenths, as the loudness counts)
            planned.silence?.let { s -> p.copy(fromMs = p.start(s.fromMs) / 100 * 100, toMs = if (s.toMs > 0) p.end(s.toMs) else p.durationMs) } ?: p
        }
        if (!plan.changes) {
            tried[r.file] = signature(planned, syncs, wanted(planned, syncs, sound))
            return report(planned)
        }
        progress(10)

        // the new sound, beside the old
        val name = "${r.file}-${System.currentTimeMillis()}.m4a"
        val part = File(ClipStore.sessionsDir, "$name.part")
        val file = File(ClipStore.sessionsDir, name)
        fun fail(why: String) {
            part.delete(); file.delete()
            AppLog.w("swap", "${r.file}: $why The session stays as it was.")
            failed(planned, why)
        }
        val delay = SwapSound.startDelay(host.codec, host.dir)
        val built = sound.build(plan, part, delay, ::waitForQuiet) { progress(10 + it * 7 / 10) }
        val envelope = built.envelope ?: return fail(built.why)
        host.step("built")
        sound.check(plan, part, envelope, ::waitForQuiet)?.let { return fail(it) }
        progress(95)
        if (!part.renameTo(file)) return fail("The new sound couldn't be written.")
        SafeWrite.sync(file)
        host.step("checked")

        // not under the feet of someone working in it
        waitWhile(500) { recording(r.file)?.let(host::busyWith) == true }
        switch(planned, plan, name, envelope)
    }

    private suspend fun switch(planned: Recording, plan: SwapPlan.Plan, name: String, envelope: List<Float>) {
        val session = planned.file
        val file = File(ClipStore.sessionsDir, name)
        val now = recording(session) ?: run { file.delete(); return say(session, null) }
        StudioProjects.flush()
        val note = Journal(session, name, now.copy(envelope = emptyList()), plan.fills, SwapProjects.moved(StudioProjects.all(), now, plan).map { it.key })
        if (!keepNote(note)) { file.delete(); return say(session, null) }
        host.step("noted")
        var done = false
        ClipStore.update(session) { x ->
            // clips made or trimmed meanwhile go through the map as they are now; anything of the sound itself changed, and it starts over
            if (x.live || x.obs != planned.obs || x.segments != planned.segments || x.durationMs != planned.durationMs) x
            else SwapPlan.apply(x, plan, AudioSeg(name, plan.fromMs, plan.toMs), envelope).also { done = true }
        }
        if (!done) { file.delete(); journal(session).delete(); return say(session, null) }
        host.step("switched")
        // not on storage: the old sound stays, and the next pass or start sees to the rest
        if (!ClipStore.stored()) return say(session, null)
        finish(note)
    }

    private fun keepNote(note: Journal) = SafeWrite.text(journal(note.session), json.encodeToString(note))

    /**
     * After a stop: finishes what was switched, and clears what wasn't. A note that can't be finished yet is left, and only
     * its own session waits. False: the list naming a new sound can't be written, so nothing else is to be started.
     */
    private suspend fun resume(): Boolean {
        val dir = ClipStore.sessionsDir
        fun allThere(pieces: List<AudioSeg>) = pieces.isNotEmpty() && pieces.all { File(dir, it.name).isFile }
        for (kept in journals()) {
            val note = read(kept)
            if (note == null) { SafeWrite.setAside(kept); kept.delete(); continue }
            val r = recording(note.session)
            if (r?.segments?.any { it.name == note.file } == true) {
                if (!ClipStore.stored()) return false
                // not under the feet of someone working in it
                if (File(dir, note.file).isFile && !host.busyWith(r)) {
                    try {
                        finish(note)
                    } catch (e: Exception) {
                        crashed(note.session, e)
                    } catch (e: OutOfMemoryError) {
                        crashed(note.session, e)
                    }
                }
            } else {
                // the new sound goes only where the session has all its own, or the person deleted the session
                if (if (r != null) allThere(r.segments) else note.session in ClipStore.deleted.entries) File(dir, note.file).delete()
                kept.delete()
            }
        }
        // what a stop left behind half made. A new sound nothing names goes only where the session has all its own
        val recs = ClipStore.recordings.value
        val named = recs.flatMap { r -> r.audioSegments().map { it.name } }.toSet()
        for (f in dir.listFiles().orEmpty()) {
            val of = SWAP_NAME.matchEntire(f.name.removeSuffix(".part"))?.groupValues?.get(1) ?: continue
            if (f.name in named || "sessions/${f.name}" in ClipStore.keep) continue
            val r = recs.firstOrNull { it.file == of } ?: continue
            if (f.name.endsWith(".part") || allThere(r.segments)) f.delete()
        }
        return true
    }

    /**
     * Moves the project [key] onto the new sound, as it is now (with whatever the person has done to it since), once: one
     * marked as moved, or opened since and so at its clip's new times already, stays.
     */
    private fun moveProject(key: String, note: Journal, now: Recording) {
        val p = StudioProjects.load(key)?.takeIf { it.movedTo != note.file } ?: return
        val id = p.clip.ifEmpty { p.key }.split('|').getOrNull(1)
        val clip = now.clips.firstOrNull { it.id == id }
        val was = note.before.clips.firstOrNull { it.id == id }
        fun at(c: Clip) = p.clipStart == c.startMs && p.clipEnd == c.endMs
        if (clip != null && at(clip) && (was == null || !at(was))) return
        StudioProjects.save(SwapProjects.moved(p, SwapPlan.Plan(emptyList(), note.fills, 0, emptyList(), emptyList())).copy(movedTo = note.file))
    }

    /**
     * The new sound is in the list, and the list is on storage: everything that follows from it. Each part is done whether
     * or not another fails, and all are safe to do twice. A failure is thrown at the end, so the note is kept and tried
     * again; after [MOST_FINISHES] passes it is put aside.
     */
    private suspend fun finish(note: Journal) {
        val now = recording(note.session) ?: return
        var fault: Throwable? = null
        suspend fun part(work: suspend () -> Unit) {
            try { work() } catch (e: Exception) { fault = e } catch (e: OutOfMemoryError) { fault = e }
        }
        part { moved(note.before, now, host) }
        part { Moved.save() }
        note.moving.forEach { key -> part { moveProject(key, note, now) } }
        part { StudioProjects.flush() }
        part { host.switched(note.before, now) }
        host.step("followed")
        // the old pieces, unless anything still names one
        part {
            val named = ClipStore.recordings.value.flatMap { r -> r.audioSegments().map { it.name } }.toSet()
            for (s in note.before.segments) if (s.name !in named) File(ClipStore.sessionsDir, s.name).delete()
        }
        host.step("cleared")
        part { host.cutClips(now) }
        part { release(now.obsFiles()) }
        fault?.let {
            if (note.failures + 1 < MOST_FINISHES) throw it
            AppLog.w("swap", "${note.session}: some of what follows its new sound can't be done. The note is put aside.")
            SafeWrite.setAside(journal(note.session))
        }
        journal(note.session).delete()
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
            // a clip where its session has no sound takes its own from the copy first
            val silent = parts.map { it.first }.distinct().flatMap { r ->
                val sound = sound(r)
                r.clips.filter { r.partIn(file, it) != null && !sound.has(it.startMs, it.endMs) }.map { r to it }
            }
            if (silent.any { (r, c) -> !host.soundFor(r, c) }) continue
            host.takeIn(file)
        }
    }
}
