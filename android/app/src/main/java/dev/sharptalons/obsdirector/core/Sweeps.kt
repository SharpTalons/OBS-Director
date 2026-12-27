package dev.sharptalons.obsdirector.core

import java.io.File

/**
 * The clearing away of files nothing needs any more. What the person deleted goes. A file that is only *not in the list*
 * goes when the list can be trusted ([ClipStore.loadedOk]), and never when such files are most of the folder.
 */
object Sweeps {
    private const val FEW = 5

    /**
     * Whether [unexplained] of a folder's [total] files may go for want of an entry. More than half of them (and more than
     * [FEW]) says the list is wrong, not the files.
     */
    fun allowed(what: String, total: Int, unexplained: Int): Boolean {
        val ok = unexplained <= FEW || unexplained * 2 <= total
        if (!ok) AppLog.w("store", "$unexplained of $total files in $what belong to nothing in the list. None were deleted.")
        return ok
    }

    /** Deletes [explained] (the person's own deletions and replaced copies), and [unexplained] if there aren't too many. */
    fun clear(what: String, total: Int, explained: List<File>, unexplained: List<File>) {
        explained.forEach { it.delete() }
        if (allowed(what, total, unexplained.size)) unexplained.forEach { it.delete() }
    }

    /** Clips' own copies of their sound (filesDir/clipaudio). [held]: names an Undo may still need. */
    fun clipAudio(dir: File, recs: List<Recording>, gone: Deleted, keep: Set<String>, held: Set<String>) {
        val files = dir.listFiles().orEmpty()
        val used = recs.flatMap { r -> r.clips.map { it.ownFile } }.toSet() + held
        val clips = recs.flatMap { r -> r.clips }.associateBy { it.id }
        val explained = ArrayList<File>()
        val unexplained = ArrayList<File>()
        for (f in files) {
            if (f.name in used || "clipaudio/${f.name}" in keep) continue
            val id = Rescue.ownName(f.name)?.clip
            val clip = id?.let { clips[it] }
            when {
                // an older cut of a clip whose present one is there
                clip != null -> if (clip.ownFile.isNotEmpty() && File(dir, clip.ownFile).exists()) explained += f
                id != null && id in gone.clips -> explained += f
                else -> unexplained += f
            }
        }
        clear("clipaudio", files.size, explained, unexplained)
    }

    /** Sound mended from the OBS copy (filesDir/repaired), with its loudness file. It can be made again. */
    fun repaired(dir: File, recs: List<Recording>, gone: Deleted, keep: Set<String>, held: Set<String>) {
        val files = dir.listFiles().orEmpty()
        val used = held + recs.flatMap { r -> r.clips.map { it.repairedFile } }
        val ids = recs.flatMap { r -> r.clips.map { it.id } }.toSet()
        val explained = ArrayList<File>()
        val unexplained = ArrayList<File>()
        for (f in files) {
            val name = f.name.removeSuffix(".env")
            if (name in used || "repaired/${f.name}" in keep) continue
            // "<clip id>-<when>.m4a", or a copy's "<entry>-<clip id>-<when>-obs.m4a"
            val id = Rescue.ownName(name.replace("-obs.m4a", ".m4a"))?.clip ?: name.substringBeforeLast('-')
            if (id in ids || id in gone.clips) explained += f else unexplained += f
        }
        clear("repaired", files.size, explained, unexplained)
    }
}
