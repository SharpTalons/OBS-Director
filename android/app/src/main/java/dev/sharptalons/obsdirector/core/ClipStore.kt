package dev.sharptalons.obsdirector.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.encodeToStream
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** What the person deleted: nothing of it is brought back by a rescue. */
@Serializable
data class Deleted(val clips: Set<String> = emptySet(), val entries: Set<String> = emptySet())

/** Where getting the recordings back stands, kept on disk until it is done. */
@Serializable
data class RescueState(
    /** the list can't be trusted: nothing is cleared away for want of a clip in it */
    val needed: Boolean = false,
    /** the PC's lists are still to be looked at */
    val askPc: Boolean = false,
    /** recordings.json couldn't be read */
    val listBad: Boolean = false,
    /** how much has come back, for the message; 0 once it is dismissed */
    val gotRecordings: Int = 0,
    val gotClips: Int = 0,
    /** files a rescue couldn't account for: never cleared away */
    val keep: Set<String> = emptySet(),
    /** a rescue has finished on this phone */
    val done: Boolean = false,
    /** the list files as they were have been put aside for this rescue */
    val aside: Boolean = false,
    /** how far what an earlier rescue wrote has been put right ([Rescue.heal]) */
    val healed: Int = 0,
)

/** Recordings and their clips, kept as one JSON file on this device. */
object ClipStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private lateinit var folder: File
    private lateinit var file: File
    lateinit var sessionsDir: File
        private set
    /** each entry's loudness, beside the list */
    private lateinit var loudness: LoudnessFiles
    private val state = MutableStateFlow<List<Recording>>(emptyList())
    val recordings: StateFlow<List<Recording>> get() = state

    private val rescueState = MutableStateFlow(RescueState())
    val rescue: StateFlow<RescueState> get() = rescueState
    val keep: Set<String> get() = rescueState.value.keep
    @Volatile var deleted = Deleted()
        private set

    /** Whether the newest list is on storage. */
    @Volatile var lastWriteOk = true
        private set

    /** every save asked for has the next number; [written] is the newest one known to be on storage */
    private val asked = java.util.concurrent.atomic.AtomicLong()
    @Volatile private var written = 0L
    /** the number of the newest save asked for */
    internal val ticket: Long get() = asked.get()

    /** Whether the save numbered [n], or a newer one, is on storage. */
    internal fun isWritten(n: Long = ticket) = written >= n

    /** Whether the newest list is on storage, asking for it to be written again if the last write failed. */
    internal fun stored(): Boolean {
        SafeWrite.flush()
        if (!isWritten()) {
            synchronized(this) { save(state.value) }
            SafeWrite.flush()
        }
        return isWritten()
    }

    /** what deleted.json says now */
    private var deletedWritten = Deleted()

    /** A line for the person about how the list was read at this start; null when there is nothing to say. */
    var startNote: String? = null
        private set

    fun init(context: Context) = init(context.filesDir)

    @Synchronized
    internal fun init(dir: File) {
        SafeWrite.flush()
        folder = dir
        file = File(dir, "recordings.json")
        sessionsDir = File(dir, "sessions").apply { mkdirs() }
        loudness = LoudnessFiles(File(dir, "loudness"))
        startNote = null
        lastWriteOk = true
        deleted = kept("deleted.json") { json.decodeFromString<Deleted>(it) } ?: Deleted()
        deletedWritten = deleted
        val stateFile = File(dir, "rescue-state.json")
        var st = kept("rescue-state.json") { json.decodeFromString<RescueState>(it) }
            // there, but unreadable: a rescue was under way
            ?: RescueState(needed = stateFile.exists(), askPc = stateFile.exists())

        val main = if (!file.exists()) null else runCatching { json.decodeFromString<List<Recording>>(file.readText()) }
        val evidence = listOf("sessions", "clipaudio", "loudness").any { !File(dir, it).list().isNullOrEmpty() } || ListCopies.all(dir).isNotEmpty()
        val problem = if (main == null) evidence else main.isFailure
        val copy = if (problem) ListCopies.newestGood(dir)?.let { Rescue.merge(emptyList(), it, deleted) } else null
        val read = main?.getOrNull() ?: copy ?: emptyList()
        val orphans = Rescue.orphans(dir, read, deleted, st.keep)
        // an older version set the list aside and nothing has put it back since
        val broken = !st.done && File(dir, "recordings.broken.json").exists()
        val needed = problem || orphans || broken || st.needed
        if (needed) {
            // what there is now is kept, once, before anything writes over it
            if (problem) setAsideBroken()
            if (!st.aside) listOf("recordings.json", "recordings.json.tmp", "recordings.broken.json").forEach { SafeWrite.setAside(File(dir, it)) }
            st = st.copy(needed = true, askPc = true, aside = true, listBad = st.listBad || problem,
                gotRecordings = st.gotRecordings + if (copy != null) copy.size else 0,
                gotClips = st.gotClips + (copy?.sumOf { it.clips.size } ?: 0))
            SafeWrite.text(stateFile, json.encodeToString(st))
        }
        if (problem) {
            AppLog.e("store", "The saved clips list couldn't be read" + (main?.exceptionOrNull()?.let { ": ${it.javaClass.simpleName}" } ?: ": it is missing") +
                (if (copy != null) ". An earlier copy was used." else "."))
            if (copy != null) startNote = "Your recordings list couldn't be read, so an earlier copy was used."
        }
        rescueState.value = st
        loadedOk = !needed

        // values still in the list: written before 0.38, taken over into their own files now
        val inList = read.any { it.envelope.isNotEmpty() }
        val loaded = loudness.read(read).map { mended(it) }
        // the list as it was, before this start changes anything, into the copies
        if (loadedOk && main?.isSuccess == true) SafeWrite.after { ListCopies.rotate(dir, read) }
        // a session still marked live: the app was closed or killed while it ran
        interrupted = loaded.firstOrNull { it.live && it.session }?.file
        state.value = loaded.map { if (it.live && it.session) recoverAudio(it) else it.copy(live = false) }
        if (interrupted != null || inList || copy != null || loaded.indices.any { loaded[it].obs != read[it].obs }) save(state.value)
        else if (loadedOk) sweepLoudness()
    }

    /** One of the small files of this store; an unreadable one is kept aside and counts as not there. */
    private fun <T> kept(name: String, decode: (String) -> T): T? {
        val f = File(folder, name)
        if (!f.exists()) return null
        return runCatching { decode(f.readText()) }.onFailure { SafeWrite.setAside(f) }.getOrNull()
    }

    /** The unreadable list, under a name that is never written over. */
    private fun setAsideBroken() {
        if (!file.exists()) return
        val broken = File(folder, "recordings.broken.json")
        if (broken.exists()) SafeWrite.setAside(file)
        else runCatching { file.copyTo(broken); SafeWrite.sync(broken) }
    }

    private fun mended(r: Recording) = if (r.session) mendSpans(r.obs).let { if (it === r.obs) r else r.copy(obs = it) } else r

    /**
     * The list can be trusted: it was read (or there was none yet), and no rescue is under way. False before [init]. While
     * it is false nothing may be deleted for want of a clip in it.
     */
    @Volatile
    var loadedOk = false
        private set

    /** The session that was running when the app last stopped without ending it, if any. */
    var interrupted: String? = null
        private set

    /**
     * Takes in the audio of a session the app didn't get to finish: the pieces on disk that the
     * store doesn't list yet (the one being written, and any being finished), each cut back to its
     * last whole frame. Pieces follow one another without gaps, so each starts where the last ended.
     */
    private fun recoverAudio(r: Recording): Recording {
        val known = r.segments.map { it.name }.toSet() + r.silence?.files.orEmpty()
        // one carried on after time away: what isn't listed began after it
        var at = maxOf(r.segments.maxOfOrNull { it.endMs } ?: 0L, r.away.maxOfOrNull { it.atMs + it.lengthMs } ?: 0L)
        val found = ArrayList<AudioSeg>()
        sessionsDir.listFiles { f -> f.name.startsWith(r.file + "-") && f.name.endsWith(".aac") && f.name !in known }
            ?.sortedBy { it.name }
            ?.forEach { f ->
                // cut back to its last whole frame, but only read while the list isn't trusted, and never cut to nothing
                val counted = dev.sharptalons.obsdirector.audio.Adts.count(f)
                val frames = if (!loadedOk || counted == 0L) counted else runCatching { dev.sharptalons.obsdirector.audio.Adts.repair(f) }.getOrDefault(0L)
                // nothing playable in it: left where it is
                if (frames <= 0) return@forEach
                val ms = dev.sharptalons.obsdirector.audio.Adts.durationMs(frames, dev.sharptalons.obsdirector.audio.AudioEngine.RATE)
                found += AudioSeg(f.name, at, at + ms)
                at += ms
            }
        return r.copy(live = false, segments = r.segments + found, durationMs = maxOf(r.durationMs, at))
    }

    /** Takes [list] on at once; it is written on the list's thread, the newest of several quick saves being the one. */
    private fun save(list: List<Recording>) {
        state.value = list
        asked.incrementAndGet()
        SafeWrite.now(file.path) { writeNow() }
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private fun writeNow() {
        // the number first: the list read after it holds at least that save
        val n = asked.get()
        val list = state.value
        // what was deleted is on storage before a list without it, whatever order the two were asked for in
        if (!writeDeleted()) { lastWriteOk = false; return }
        // the loudness first: the JSON leaves it out only once its file has it
        val kept = loudness.write(list)
        // straight to the file, not through one big string first: the list carries every
        // session's waveform, and building it whole each save made a sudden peak in memory
        lastWriteOk = SafeWrite.write(file) { json.encodeToStream(kept, it) }
        if (lastWriteOk) {
            written = n
            sweepLoudness()
        }
    }

    /** Gone entries' loudness goes, on the other thread, and only once the list without them is in place. */
    private fun sweepLoudness() {
        val of = loudness
        SafeWrite.later("loudness:${file.path}") { synchronized(of) { if (loadedOk && lastWriteOk) of.sweep(state.value, deleted.entries, keep) } }
    }

    /** Only from the list's thread. */
    private fun writeDeleted(): Boolean {
        val now = deleted
        if (now == deletedWritten) return true
        return SafeWrite.text(File(folder, "deleted.json"), json.encodeToString(now)).also { if (it) deletedWritten = now }
    }

    private fun writeJson(name: String, text: () -> String) {
        val to = File(folder, name)
        SafeWrite.later(to.path) { SafeWrite.text(to, text()) }
    }

    private fun note(change: (Deleted) -> Deleted) {
        val next = change(deleted)
        if (next == deleted) return
        deleted = next
        SafeWrite.now(File(folder, "deleted.json").path) { writeDeleted() }
    }

    /** A clip's id, and the one it had before the PC said which clip it is: both mean it. */
    private fun names(c: Clip) = listOfNotNull(c.id, c.was.ifEmpty { null })

    private fun back(entry: String, clips: Collection<String>) = note { Deleted(it.clips - clips.toSet(), it.entries - entry) }

    private fun setRescue(change: (RescueState) -> RescueState) {
        rescueState.value = change(rescueState.value)
        writeJson("rescue-state.json") { json.encodeToString(rescueState.value) }
    }

    /**
     * Takes in what a rescue found, adding only. [done] true ends the rescue, once the list is on storage: from then the
     * list is trusted again. Returns false when it couldn't be written.
     */
    internal fun rescued(found: List<Recording>, done: Boolean = true, waitMs: Long = 30_000): Boolean {
        synchronized(this) {
            val before = state.value
            val next = mendedSound(Rescue.merge(before, found, deleted, { File(sessionsDir, it).isFile }, { File(folder, "clipaudio/$it").isFile }))
            // ending a rescue, the list is written even if nothing was added: "done" rests on that very write
            if (next != before || done) save(next)
            if (next != before) {
                setRescue { st -> st.copy(gotRecordings = st.gotRecordings + (next.size - before.size).coerceAtLeast(0),
                    gotClips = st.gotClips + next.sumOf { it.clips.size } - before.sumOf { it.clips.size }) }
            }
        }
        val mine = ticket
        SafeWrite.flush(waitMs)
        if (!isWritten(mine)) return false
        if (done) synchronized(this) {
            val rest = Rescue.unaccounted(folder, state.value)
            setRescue { it.copy(needed = false, done = true, aside = false, keep = it.keep + rest) }
            loadedOk = true
        }
        SafeWrite.flush()
        return true
    }

    /** No clip points at sound mended from the OBS copy that isn't there: it plays its live sound, and is mended again. */
    private fun mendedSound(list: List<Recording>): List<Recording> {
        val there = File(folder, "repaired").list().orEmpty().toSet()
        fun gone(c: Clip) = c.repairedFile.isNotEmpty() && c.repairedFile !in there
        if (list.none { r -> r.clips.any(::gone) }) return list
        return list.map { r -> r.copy(clips = r.clips.map { if (gone(it)) it.copy(repairedFile = "", repairedFromMs = 0, repairedToMs = 0, repairedAt = 0) else it }) }
    }

    /**
     * Takes on what [next] changes of [was] (the list, or a part of it), worked out without holding the list up. Only if
     * every entry it changes is still as it was then; false when one isn't, and nothing is done. Saved only for a change.
     */
    @Synchronized
    internal fun swap(was: List<Recording>, next: List<Recording>): Boolean {
        val before = was.associateBy { it.file }
        val after = next.associateBy { it.file }
        val touched = (before.keys + after.keys).filter { before[it] != after[it] }.toSet()
        if (touched.isEmpty()) return true
        val now = state.value
        val current = now.associateBy { it.file }
        if (touched.any { current[it] != before[it] }) return false
        save((now.filter { it.file !in touched } + touched.mapNotNull { after[it] }).sortedByDescending { it.startedAt })
        return true
    }

    /**
     * What an earlier rescue wrote has been put right. The first time, a phone with clips still guessed asks the PC once
     * more, which may know them now.
     */
    @Synchronized
    internal fun healed(version: Int) {
        if (rescueState.value.healed >= version) return
        val guessed = state.value.any { r -> r.clips.any { it.unplaced || "times" in it.guessed } }
        setRescue { it.copy(healed = version, askPc = it.askPc || guessed) }
    }

    /** The PC's lists have been looked at (or it has none). */
    @Synchronized
    internal fun askedPc() = setRescue { it.copy(askPc = false) }

    /** The message about what came back has been read. */
    @Synchronized
    fun dismissRescue() = setRescue { it.copy(gotRecordings = 0, gotClips = 0, listBad = false) }

    /** Look again: Try again on Recordings. */
    @Synchronized
    internal fun rescueAgain() {
        loadedOk = false
        setRescue { it.copy(needed = true, askPc = true) }
    }

    fun newId(): String = UUID.randomUUID().toString().take(8)

    /** A new session, which becomes the live one. */
    @Synchronized
    fun startSession(id: String): Recording {
        val rec = Recording(file = id, startedAt = System.currentTimeMillis(), live = true, session = true)
        back(id, emptyList())
        save(listOf(rec) + state.value.map { it.copy(live = false) })
        return rec
    }

    /** The ended session [id] becomes the live one again. */
    @Synchronized
    fun reopen(id: String) {
        save(state.value.map { r ->
            if (r.file != id) r.copy(live = false)
            // more may come after what was cut off its end
            else r.copy(live = true, silence = r.silence?.copy(toMs = 0))
        })
    }

    /** [a] and [b] become [joined], which has [a]'s name; nothing when either changed meanwhile. */
    @Synchronized
    internal fun joinSessions(a: Recording, b: Recording, joined: Recording): Boolean {
        val now = state.value
        if (now.none { it == a } || now.none { it == b }) return false
        note { d -> Deleted(d.clips, d.entries + b.file) }
        save(now.filter { it.file != b.file }.map { if (it.file == a.file) joined else it })
        return true
    }

    /** A session with nothing in it goes; false when it changed meanwhile. */
    @Synchronized
    internal fun removeEmpty(r: Recording): Boolean {
        if (state.value.none { it == r }) return false
        removeRecording(r.file)
        return true
    }

    /** The recording for [fileName], created if this is the first we hear of it. */
    @Synchronized
    fun ensure(fileName: String, live: Boolean): Recording {
        val list = state.value
        val found = list.firstOrNull { it.file == fileName }
        if (found != null) {
            if (found.live != live) save(list.map { if (it.file == fileName) it.copy(live = live) else it })
            return state.value.first { it.file == fileName }
        }
        val rec = Recording(file = fileName, startedAt = System.currentTimeMillis(), live = live)
        back(fileName, emptyList())
        save(listOf(rec) + list.map { if (live) it.copy(live = false) else it })
        return rec
    }

    /**
     * Takes in clips from a backup: recordings this phone doesn't have are added, and for those it
     * has, only the clips it doesn't have yet. Returns how many clips came in.
     */
    @Synchronized
    fun importClips(incoming: List<Recording>): Int {
        var list = state.value
        var added = 0
        // every id a clip has gone by: it is the same clip in whatever entry it stands
        val known = list.flatMapTo(HashSet()) { r -> r.clips.flatMap(::names) }
        for (inc in incoming) {
            back(inc.file, inc.clips.flatMap(::names))
            val have = list.firstOrNull { it.file == inc.file }
            // a list from before minutes were filled in ([SessionSwap]): its moments are later now
            val fresh = inc.clips.filter { c -> names(c).none { it in known } }
                .let { new -> if (have == null) new else SwapPlan.lacking(have, inc).let { f -> new.map { SwapPlan.later(it, f) } } }
            known += fresh.flatMap(::names)
            if (have == null) {
                if (emptied(inc, fresh)) continue
                list = list + mended(inc.copy(live = false, clips = fresh))
                added += fresh.size
            } else {
                if (fresh.isNotEmpty()) {
                    added += fresh.size
                    list = list.map { if (it.file == inc.file) it.copy(clips = (it.clips + fresh).sortedBy { c -> c.startMs }) else it }
                }
            }
        }
        // a session without clips counts too
        if (added > 0 || list.size > state.value.size) save(mendedSound(list.map { mended(it) }).sortedByDescending { it.startedAt })
        return added
    }

    /** An entry an earlier rescue pieced together whose clips are all here already, in their sessions: it stays gone. */
    private fun emptied(r: Recording, fresh: List<Clip>) = r.rebuilt && !r.session && r.clips.isNotEmpty() && fresh.isEmpty()

    /**
     * Takes in what a restore file holds: only what this phone lacks, never over anything. What was deleted, here or as
     * [gone] (the file's own note), stays away unless [bringBack].
     */
    @Synchronized
    internal fun restore(incoming: List<Recording>, gone: Deleted, bringBack: Boolean): RestoreFile.Restored {
        val before = state.value
        val here = before.flatMapTo(HashSet()) { r -> r.clips.flatMap(::names) }
        // the file's note of what was deleted is kept, for what isn't here
        if (!bringBack) note { d -> Deleted(d.clips + (gone.clips - here), d.entries + (gone.entries - before.map { it.file }.toSet())) }
        // sound mended from the OBS copy went with the app's data: such a clip is as one never mended
        val there = File(folder, "repaired").list().orEmpty().toSet()
        val files = before.mapTo(HashSet()) { it.file }
        val theirs = incoming.filterNot { r -> r.file !in files && emptied(r, r.clips.filter { c -> names(c).none { it in here } }) }.map { r -> r.copy(clips = r.clips.map {
            if (it.repairedFile.isEmpty() || it.repairedFile in there) it
            else it.copy(repairedFile = "", repairedFromMs = 0, repairedToMs = 0, repairedAt = 0, audioSource = "live", sourceChosen = false)
        }) }
        val next = mendedSound(Rescue.merge(before, theirs, if (bringBack) Deleted() else deleted, { true },
            { File(folder, "clipaudio/$it").isFile })).map { mended(it) }
        val got = RestoreFile.Restored(next.size - before.size, next.sumOf { it.clips.size } - before.sumOf { it.clips.size })
        if (next == before) return got
        if (bringBack) {
            val came = next.flatMap { r -> r.clips.flatMap(::names) }.toSet() - here
            val entries = next.map { it.file }.toSet() - before.map { it.file }.toSet()
            note { d -> Deleted(d.clips - came, d.entries - entries) }
        }
        save(loudness.read(next))
        if (rescueState.value.needed) setRescue { it.copy(gotRecordings = it.gotRecordings + got.recordings, gotClips = it.gotClips + got.clips) }
        else if (rescueState.value.listBad) setRescue { it.copy(listBad = false) }
        return got
    }

    @Synchronized
    fun update(fileName: String, change: (Recording) -> Recording) {
        save(state.value.map { if (it.file == fileName) change(it) else it })
    }

    /** Adds [clip]; false when that recording isn't here any more. */
    @Synchronized
    fun addClip(fileName: String, clip: Clip): Boolean {
        var added = false
        // an Undo brings back what had been noted as deleted
        note { Deleted(it.clips - names(clip).toSet(), it.entries) }
        update(fileName) { r -> added = true; r.copy(clips = (r.clips + clip).sortedBy { it.startMs }) }
        if (added) ClipKeeper.schedule(fileName, clip.id)
        return added
    }

    fun updateClip(fileName: String, clip: Clip) {
        var was: Clip? = null
        update(fileName) { r -> r.copy(clips = r.clips.map { if (it.id == clip.id) { was = it; changed(it, clip) } else it }.sortedBy { it.startMs }) }
        ClipKeeper.schedule(fileName, clip.id)
        // cut otherwise than before: a video asked for and not here yet is asked for again
        was?.let { if (VideoQueue.cut(it) != VideoQueue.cut(clip)) PhoneVideos.recut(clip.id) }
    }

    /** What the person changes is no longer a guess: a later source won't write over it. */
    private fun changed(old: Clip, edit: Clip): Clip {
        // Tighten's Undo puts the clip back as it was, the marks of how sure its place is with it
        if (old.tight != null && edit == Tighten.undo(old)) return edit
        val retimed = old.startMs != edit.startMs || old.endMs != edit.endMs || old.skips != edit.skips
        // their times end any estimate; an estimated clip was set by its own copy, which it goes on playing
        // cut anew by hand: what Tighten remembered is of no use any more (Tighten and its Undo set it themselves)
        val new = if (!retimed) edit else edit.copy(unplaced = false, timed = false, tight = edit.tight.takeIf { it != old.tight },
            ownOnly = edit.ownOnly || (old.unplaced || edit.unplaced) && edit.ownFile.isNotEmpty())
        if (new.guessed.isEmpty()) return new
        val set = listOfNotNull("times".takeIf { retimed },
            "note".takeIf { old.note != new.note }, "tags".takeIf { old.tags != new.tags }, "number".takeIf { old.number != new.number },
            "name".takeIf { old.name != new.name }, "favourite".takeIf { old.favourite != new.favourite })
        return if (set.isEmpty()) new else new.copy(guessed = new.guessed - set.toSet() - "sound")
    }

    @Synchronized
    fun removeClip(fileName: String, clipId: String) {
        val clip = state.value.firstOrNull { it.file == fileName }?.clips?.firstOrNull { it.id == clipId }
        note { Deleted(it.clips + (clip?.let(::names) ?: listOf(clipId)), it.entries) }
        update(fileName) { r -> r.copy(clips = r.clips.filterNot { it.id == clipId }) }
        ClipKeeper.sweep()
    }

    /** Deletes one recording from this phone: its clips, notes and saved audio. The file on the PC stays. */
    @Synchronized
    fun removeRecording(fileName: String) {
        val list = state.value
        val r = list.firstOrNull { it.file == fileName } ?: return
        note { d -> Deleted(d.clips + r.clips.flatMap(::names), d.entries + fileName) }
        save(list.filterNot { it.file == fileName })
        // a list the person has since emptied isn't one that couldn't be read
        if (rescueState.value.listBad) setRescue { it.copy(listBad = false) }
        // after the note that they were deleted is on storage
        SafeWrite.urgent { SafeWrite.after { deleteAudio(r) } }
        ClipKeeper.sweep()
    }

    /**
     * Deletes every recording kept on this phone, and everything a rescue could bring them back from. The one OBS is
     * recording now stays (its audio is still being saved) but loses its clips. Returns how many recordings were deleted.
     */
    @Synchronized
    fun clearAll(): Int {
        SafeWrite.flush()
        val list = state.value
        val (live, done) = list.partition { it.live }
        val names = live.map { it.file }.toSet()
        val own = File(folder, "clipaudio").listFiles().orEmpty()
        val copies = ListCopies.all(folder).flatMap { f -> runCatching { ListCopies.salvage(f.readText()) }.getOrDefault(emptyList()) }
        val clips = (list + copies).flatMap { r -> r.clips.flatMap(::names) } + own.mapNotNull { Rescue.ownName(it.name)?.clip } +
            Rescue.hints(folder).map { it.clip }
        val entries = done.map { it.file } + copies.map { it.file } + own.mapNotNull { Rescue.ownName(it.name)?.entry } +
            sessionsDir.list().orEmpty().map { Rescue.piece(it).first }
        note { d -> Deleted(d.clips + clips, d.entries + entries.filter { it !in names }) }
        SafeWrite.flush()
        sessionsDir.listFiles().orEmpty().filter { Rescue.piece(it.name).first !in names }.forEach { it.delete() }
        done.forEach { deleteAudio(it) }
        own.forEach { it.delete() }
        File(folder, "repaired").listFiles()?.forEach { it.delete() }
        (ListCopies.all(folder) + File(folder, "rescue").listFiles().orEmpty()).forEach { it.delete() }
        loadedOk = true
        setRescue { RescueState(done = true, healed = it.healed) }
        save(live.map { it.copy(clips = emptyList()) })
        return done.size
    }

    private fun deleteAudio(r: Recording) =
        (r.audioSegments().map { it.name } + r.silence?.files.orEmpty()).forEach { File(sessionsDir, it).delete() }

    /** The saved audio of [rec] that overlaps [fromMs]..[toMs], as files and where each starts. */
    fun audioFor(rec: Recording, fromMs: Long, toMs: Long, segments: List<AudioSeg> = rec.audioSegments()): List<Pair<File, Long>> =
        segments.filter { it.endMs > fromMs && it.startMs < toMs }.sortedBy { it.startMs }
            .map { File(sessionsDir, it.name) to it.startMs }.filter { it.first.exists() }

    /**
     * On the auto-delete day, a session with no clips (and no OBS recording) goes whole, its sound
     * with it. A session with clips is kept, with its full session sound, until it's deleted by hand.
     */
    fun pruneOldAudio(days: Int) {
        if (days <= 0 || !loadedOk) return
        val cutoff = System.currentTimeMillis() - days * 86_400_000L
        val list = state.value
        // a session with no clips and no OBS recording is only its sound: on the auto-delete day it goes whole.
        // One a rescue pieced together is not: nobody knows what was in it
        val quiet = list.filter { !it.live && it.session && !it.rebuilt && it.clips.isEmpty() && it.obs.isEmpty() && it.startedAt < cutoff }
        if (quiet.isEmpty()) return
        val doomed = quiet.sumOf { r -> r.audioSegments().count { File(sessionsDir, it.name).exists() } }
        if (!Sweeps.allowed("sessions", sessionsDir.list()?.size ?: 0, doomed)) return
        quiet.forEach { AppLog.i("store", "Deleting ${it.file}: no clips, no OBS recording, older than $days days.") }
        note { d -> Deleted(d.clips, d.entries + quiet.map { it.file }) }
        save(list.filterNot { q -> quiet.any { it.file == q.file } })
        SafeWrite.urgent { SafeWrite.after { quiet.forEach { deleteAudio(it) } } }
    }
}
