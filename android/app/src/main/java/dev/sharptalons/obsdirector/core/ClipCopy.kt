package dev.sharptalons.obsdirector.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * "Save as copy" in Edit audio: a new clip in the same recording, made of the ends and cut-outs on screen. The original
 * isn't touched. The copy takes its note and tags; everything else is that of a clip just made here, so its video, queue
 * and booth state stay with the original.
 *
 * The session's sound belongs to the recording, so both clips read it, and [ClipKeeper] cuts the copy a file of its own
 * from it like any new clip. A sound file only the original has (its own copy, where the session's sound has gone, or the
 * one mended from OBS) is copied, so deleting either clip leaves the other's.
 */
object ClipCopy {
    /** how much of a clip's end the session's pieces may fall short by and still count as holding it */
    private const val SHORT_MS = 1_000L
    /** the most that may be missing between two pieces */
    private const val JOIN_MS = 100L
    /** the longest name a clip can be given */
    const val NAME_MAX = 80
    private val COPY = Regex(" copy( \\d{1,6})?$")

    /** The name offered for a copy of [c]: its own with "copy", and a number where that is taken. */
    fun suggestName(all: List<Recording>, c: Clip): String {
        val own = c.label.trim().ifEmpty { if (c.number > 0) "Clip ${c.number}" else "Clip" }.replace(Regex("\\s+"), " ")
        val base = own.replace(COPY, "").take(NAME_MAX - " copy 999999".length).trim()
        val taken = all.flatMapTo(HashSet()) { r -> r.clips.map { it.title.trim() } }
        return generateSequence(1) { it + 1 }.map { if (it == 1) "$base copy" else "$base copy $it" }.first { it !in taken }
    }

    /** The copy of [c] as it is to be saved. [reserved]: the name and number a clip still running will take. */
    fun of(all: List<Recording>, r: Recording, c: Clip, startMs: Long, endMs: Long, skips: List<Skip>, id: String, now: Long,
           pc: String, reserved: Pair<String, Int>? = null, title: String = ""): Clip {
        // counted by name as new clips are; a clip from before names counts within its own recording
        val same = (if (c.name.isBlank()) r.clips else all.flatMap { it.clips }).filter { it.name == c.name }
        var number = maxOf(same.size, same.maxOfOrNull { it.number } ?: 0) + 1
        if (reserved != null && reserved.first == c.name) number = maxOf(number, reserved.second + 1)
        val copy = Clip(id = id, startMs = startMs, endMs = endMs, note = c.note, tags = c.tags, createdAt = now, name = c.name,
            number = number, title = title.trim().take(NAME_MAX), pc = pc, audioSource = c.audioSource, sourceChosen = c.sourceChosen, skips = skips,
            rebuilt = c.rebuilt, unplaced = c.unplaced, timed = c.timed, ownOnly = c.ownOnly)
        return copy.copy(skips = copy.cleanSkips())
    }

    /** Whether the session's saved [segments] hold all of [fromMs]..[toMs]. */
    fun covered(segments: List<AudioSeg>, fromMs: Long, toMs: Long, exists: (String) -> Boolean): Boolean {
        var at = fromMs
        for (s in segments.sortedBy { it.startMs }) {
            if (s.endMs <= at || !exists(s.name)) continue
            if (s.startMs > at + JOIN_MS) break
            at = s.endMs
        }
        return at >= toMs - SHORT_MS
    }

    /**
     * [copy] with the sound files it can't do without, copied from [original]'s under names of its own ([stem]).
     * [sessionHasIt]: the session's sound holds the copy's part. [hold] is told each name before the file is there, so
     * nothing clears it away before the clip is saved. A file that can't be copied is left out.
     */
    fun withSound(original: Clip, copy: Clip, sessionHasIt: Boolean, ownDir: File, repairedDir: File, stem: String,
                  hold: (String) -> Unit = {}): Clip {
        fun take(dir: File, from: String, to: String): Boolean {
            val f = File(dir, from)
            if (from.isEmpty() || !f.isFile) return false
            hold(to)
            return runCatching { f.copyTo(File(dir, to), overwrite = true) }.onFailure { File(dir, to).delete() }.isSuccess
        }
        var out = copy
        if (!sessionHasIt && take(ownDir, original.ownFile, "$stem.m4a"))
            out = out.copy(ownFile = "$stem.m4a", ownFromMs = original.ownFromMs, ownToMs = original.ownToMs)
        // the mended sound, while it is what plays and it holds the copy
        if (original.obsCovers(copy.startMs, copy.endMs)) {
            val name = "$stem-obs.m4a"
            if (take(repairedDir, original.repairedFile, name)) {
                take(repairedDir, "${original.repairedFile}.env", "$name.env")
                out = out.copy(repairedFile = name, repairedFromMs = original.repairedFromMs, repairedToMs = original.repairedToMs,
                    repairedAt = original.repairedAt)
            }
        }
        // said to be OBS's sound only with the file there; else the clip plays the session's sound
        return if (out.audioSource == "obs" && out.repairedFile.isEmpty()) out.copy(audioSource = "live") else out
    }

    /** Saves the copy of [c] with these ends and cut-outs, its sound with it, and returns it; null when the recording has gone meanwhile. */
    suspend fun save(r: Recording, c: Clip, startMs: Long, endMs: Long, skips: List<Skip>, title: String = ""): Clip? = withContext(Dispatchers.IO) {
        val id = ClipStore.newId()
        val now = System.currentTimeMillis()
        val pc = Director.pc.value?.name ?: Prefs.settings.value.lastPcName
        val copy = of(ClipStore.recordings.value, r, c, startMs, endMs, skips, id, now, pc, Director.reservedClip(), title)
        // a clip whose place in the session is a guess has its sound only in its own copy
        val has = !c.fromOwn && (Director.liveLengthMs(r.file) != null ||
            covered(r.audioSegments(), copy.startMs, copy.endMs) { File(ClipStore.sessionsDir, it).isFile })
        val held = ArrayList<String>()
        val made = withSound(c, copy, has, ClipKeeper.dir, RepairManager.dir, "${r.file}-$id-$now") {
            held += it; ClipKeeper.hold(listOf(it)); RepairManager.hold(it)
        }
        val added = ClipStore.addClip(r.file, made)
        ClipKeeper.release(held)
        RepairManager.release(held)
        if (!added) return@withContext null
        CaptionStore.copy(c.id, made.id)
        made
    }
}
