package dev.sharptalons.obsdirector.core

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import java.io.File

/*
 * Whether every file an export needs is there and can be read, asked before it starts, off the main thread. Videos the
 * project has lost are also said on the export sheet as it opens; this covers the rest: sounds, the song, photos, and a
 * file that is there but can't be read.
 */
object ExportFiles {
    enum class Media { VIDEO, SOUND, SONG, PHOTO, THUMBNAIL }
    enum class Fault { GONE, UNREADABLE }

    /** "The song 'X' isn't on this phone any more. Take it out or add it again." */
    fun words(kind: Media, name: String, fault: Fault): String =
        (if (name == "the clip's sound") "The clip's sound " else "The ${kind.name.lowercase()} '$name' ") +
        (if (fault == Fault.GONE) "isn't on this phone any more" else "can't be read") + ". Take it out or add it again."

    /**
     * What to say of the first file of [p] that can't be used, or null when all can. [nameOf] is what a part's video is
     * called; [clipSound] the file a part with no path of its own plays; [check] looks at one file.
     */
    fun unusable(p: StudioProject, nameOf: (VideoPart) -> String, clipSound: Pair<String, String>?, check: (String, Media) -> Fault?): String? {
        // what is hidden or muted isn't asked of the export
        val v = Layers.visible(p)
        val seen = HashSet<Pair<String, Media>>()
        fun look(path: String, kind: Media, name: () -> String): String? =
            if (path.isEmpty() || !seen.add(path to kind)) null else check(path, kind)?.let { words(kind, name(), it) }
        for (q in v.parts) look(q.path, if (q.card) Media.PHOTO else Media.VIDEO) { nameOf(q) }?.let { return it }
        for (s in Layers.audioPlan(p)) {
            if (s.key == Layers.MUSIC) look(s.path, Media.SONG) { p.music?.name.orEmpty() }?.let { return it }
            else if (s.path.isNotEmpty()) look(s.path, Media.SOUND) { nameOf(VideoPart(s.path, s.fromMs, s.toMs, src = s.key)) }?.let { return it }
            else clipSound?.let { (path, name) -> look(path, Media.SOUND) { name }?.let { return it } }
        }
        // photos by their place among them, as the export sheet counts them
        val photos = (v.shots.map { it.path } + v.photos.sortedBy { it.fromMs }.map { it.path }).filter { it.isNotEmpty() }.distinct()
        photos.forEachIndexed { i, path -> look(path, Media.PHOTO) { "Photo ${i + 1}" }?.let { return it } }
        if (v.cover.isNotBlank()) look(v.cover, Media.THUMBNAIL) { "Thumbnail" }?.let { return it }
        return null
    }

    /** One file looked at: opened far enough to know it can be used. Not on the main thread. */
    fun check(context: Context, path: String, kind: Media): Fault? {
        val uri = StudioExport.uriOf(path)
        if (uri.scheme == "content") return if (runCatching { context.contentResolver.openInputStream(uri)!!.use { it.read() } >= 0 }.getOrDefault(false)) null else Fault.UNREADABLE
        val file = File(uri.path ?: path)
        if (!file.exists()) return Fault.GONE
        if (!file.canRead() || file.length() == 0L) return Fault.UNREADABLE
        val fine = runCatching {
            if (kind == Media.PHOTO || kind == Media.THUMBNAIL) {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, o)
                o.outWidth > 0
            } else MediaExtractor().let { x -> try { x.setDataSource(file.path); x.trackCount > 0 } finally { x.release() } }
        }.getOrDefault(false)
        return if (fine) null else Fault.UNREADABLE
    }
}
