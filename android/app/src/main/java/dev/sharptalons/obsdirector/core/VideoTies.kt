package dev.sharptalons.obsdirector.core

import java.io.File
import java.io.InputStream
import kotlin.math.abs

/**
 * A video is shown through its clip, by "OBS file|clip id". After the list was lost and rebuilt, a clip can have another
 * id than the one its video was made with. These find the clip again. Nothing is guessed between two.
 */
object VideoTies {
    /** how far a clip may be from the video's place: in the same recording's own times, and by two clocks */
    private const val IN_FILE = 10_000L
    private const val BY_CLOCKS = 15_000L
    private const val LENGTH = 3_000L
    /** a clip found by its name must still be of about the same day, where both times are known */
    private const val SAME_DAY = 36 * 3_600_000L
    private val NAMED = Regex("^Clip (\\d+)(?: – (.*))? · [^·]+\\.mp4$")

    /**
     * "video key" -> the id its clip has now, for each video whose clip isn't found by its own id. [starts]: when the PC
     * says its recordings began; [gone]: the clips the person deleted, whose videos go to no other.
     */
    fun find(videos: Collection<PhoneVideo>, recordings: List<Recording>, starts: Map<String, Long>, gone: Set<String>): Map<String, String> {
        val clips = recordings.flatMap { r -> r.clips.map { r to it } }
        val ids = clips.map { it.second.id }.toSet()
        val taken = videos.map { it.key }.toHashSet()
        val out = LinkedHashMap<String, String>()
        fun tie(v: PhoneVideo, found: List<Pair<Recording, Clip>>) {
            val id = found.map { it.second.id }.distinct().singleOrNull() ?: return
            if (taken.add("${v.obsFile}|$id")) out[v.key] = id
        }
        val lost = videos.filter { it.clipId !in ids }
        // the surest first, so a looser match never takes a clip from a sure one
        for (v in lost) tie(v, clips.filter { it.second.was == v.clipId })
        // a booth-list clip may be someone else's: only its id says which it is
        val own = lost.filter { it.clipId !in gone && !it.clipId.startsWith("booth-") }
        for (v in own.filter { it.key !in out }) tie(v, byTimes(v, clips, starts))
        for (v in own.filter { it.key !in out && byTimes(it, clips, starts).isEmpty() }) tie(v, byName(v, clips, starts))
        return out
    }

    private fun startOf(file: String, starts: Map<String, Long>) = starts[file]?.takeIf { it > 0 } ?: Rescue.nameDate(file)

    private fun byTimes(v: PhoneVideo, clips: List<Pair<Recording, Clip>>, starts: Map<String, Long>): List<Pair<Recording, Clip>> {
        val length = v.toMs - v.fromMs
        if (length <= 0) return emptyList()
        val start = startOf(v.obsFile, starts)
        return clips.filter { (r, c) ->
            val part = r.partIn(v.obsFile, c)
            when {
                part != null -> abs(part.startMs - v.fromMs) <= IN_FILE && abs(part.endMs - part.startMs - length) <= LENGTH
                !r.session || r.startGuessed || start == null -> false
                else -> {
                    val at = start + v.fromMs - r.startedAt
                    abs(c.startMs - at) <= BY_CLOCKS && abs(c.lengthMs - length) <= LENGTH &&
                        // OBS records one file at a time
                        r.obs.none { it.file != v.obsFile && it.fromMs < c.endMs && it.toMs > c.startMs }
                }
            }
        }
    }

    /** By the number and note in the video's name, with the same length. */
    private fun byName(v: PhoneVideo, clips: List<Pair<Recording, Clip>>, starts: Map<String, Long>): List<Pair<Recording, Clip>> {
        val m = NAMED.matchEntire(v.name) ?: return emptyList()
        val number = m.groupValues[1].toIntOrNull() ?: return emptyList()
        val note = m.groupValues[2]
        val start = startOf(v.obsFile, starts)
        return clips.filter { (r, c) ->
            c.number == number && safe(c.label.trim()) == note && v.lengthMs > 0 && abs(c.keptMs - v.lengthMs) <= LENGTH &&
                (start == null || r.startGuessed || abs(r.startedAt + (if (r.session) c.startMs else 0) - start) <= SAME_DAY)
        }
    }

    /** as a file's name has it */
    private fun safe(s: String) = s.replace(Regex("[\\\\/:*?\"<>|]"), "_")
}

/** The list as kept: the videos whose working file is here, and those whose file is gone (their saved copy may not be). */
internal fun splitVideos(all: List<PhoneVideo>): Pair<List<PhoneVideo>, List<PhoneVideo>> = all.partition { File(it.path).exists() }

/**
 * Copies [v]'s saved copy back to its working file; false, with nothing left behind, when it can't be read whole or [place],
 * which is given the whole copy to put there, says no.
 */
internal fun copyBack(v: PhoneVideo, place: (File) -> Boolean = { SafeWrite.replace(it, File(v.path)); true }, open: () -> InputStream?): Boolean {
    val part = File(v.path + ".back")
    return runCatching {
        part.parentFile?.mkdirs()
        val got = open()?.use { from -> part.outputStream().use { from.copyTo(it) } } ?: 0L
        check(got > 0) { "nothing to read" }
        SafeWrite.sync(part)
        place(part)
    }.getOrDefault(false).also { if (!it) part.delete() }
}
