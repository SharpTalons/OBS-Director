package dev.sharptalons.obsdirector.core

import android.content.Context
import androidx.core.content.edit
import dev.sharptalons.obsdirector.audio.ClipPlaylist
import java.io.File

/**
 * The phone's own sound of OBS recording [file], to play it at once without the PC's copy: every session piece in [dir]
 * that was heard while OBS recorded it, as playlist items in the recording's own time, in order, none overlapping.
 * Time the phone wasn't connected is a hole.
 */
internal fun ownSound(recs: List<Recording>, file: String, dir: File, exists: (File) -> Boolean = { it.exists() }): List<ClipPlaylist.Item> {
    val found = ArrayList<ClipPlaylist.Item>()
    for (r in recs) {
        if (!r.session) continue
        for (s in r.obs) {
            if (s.file != file) continue
            for (g in r.segments) {
                val a = maxOf(g.startMs, s.fromMs); val b = minOf(g.endMs, s.toMs)
                if (b <= a) continue
                val f = File(dir, g.name)
                if (exists(f)) found += ClipPlaylist.Item(f, a - g.startMs, b - g.startMs, (s.obsStartMs + a - s.fromMs).coerceAtLeast(0))
            }
        }
    }
    found.sortBy { it.atMs }
    val out = ArrayList<ClipPlaylist.Item>(found.size)
    var end = 0L
    for (x in found) {
        val cut = (end - x.atMs).coerceAtLeast(0)
        // (a sliver isn't worth an item of its own)
        if (x.fileToMs - x.fileFromMs - cut < 100) continue
        out += if (cut == 0L) x else x.copy(fileFromMs = x.fileFromMs + cut, atMs = x.atMs + cut)
        end = x.atMs + (x.fileToMs - x.fileFromMs)
    }
    return out
}

/** Whether these pieces are at least half of a recording [lengthMs] long: enough to play in place of the PC's copy. */
internal fun coversHalf(pieces: List<ClipPlaylist.Item>, lengthMs: Long): Boolean =
    lengthMs > 0 && pieces.sumOf { it.fileToMs - it.fileFromMs } * 2 >= lengthMs

/**
 * How long a sound file is taken to be before it is read: as the PC measured it, else as read before, else as long as the
 * recording was seen to be (0: not known). The second is whether the file still has to be read.
 */
internal fun pickLength(trueMs: Long, rememberedMs: Long?, knownMs: Long): Pair<Long, Boolean> = when {
    trueMs > 0 -> trueMs to false
    rememberedMs != null && rememberedMs > 0 -> rememberedMs to false
    else -> knownMs to true
}

/** Sound files' lengths as read once, by path, size and date, so Play doesn't wait for a read. */
internal object SoundLengths {
    private var store: android.content.SharedPreferences? = null
    fun init(context: Context) { store = context.getSharedPreferences("soundLengths", Context.MODE_PRIVATE) }

    private fun key(f: File) = "${f.path}|${f.length()}|${f.lastModified()}"
    fun of(f: File): Long? = store?.getLong(key(f), 0L)?.takeIf { it > 0 }

    /** Reads how long [f] is and remembers it (off the main thread); null when it can't be read. */
    fun read(f: File): Long? = runCatching {
        android.media.MediaMetadataRetriever().run {
            try { setDataSource(f.path); extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() } finally { release() }
        }
    }.getOrNull()?.takeIf { it > 0 }?.also { ms -> store?.edit { putLong(key(f), ms) } }
}
