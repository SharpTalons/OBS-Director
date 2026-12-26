package dev.sharptalons.obsdirector.core

import java.io.File
import java.io.FileOutputStream
import java.net.URI

/*
 * The saved files as plain java.io files (no Android here, so tests run them in temporary folders): writing without ever
 * overwriting or leaving a half file that looks finished, their file: addresses, and moving what older versions saved in
 * Movies, Music and Download into the one OBS Director folder.
 */

/** Where a saved file can go, in the order they are tried. */
enum class Place { CHOSEN, MAIN, DOWNLOAD }

/** The person's own folder first, then the main folder (with access to it), then Download: a failure falls to the next. */
fun savePlaces(chosen: Boolean, access: Boolean): List<Place> =
    listOfNotNull(Place.CHOSEN.takeIf { chosen }, Place.MAIN.takeIf { access }, Place.DOWNLOAD)

/** The three things a file move does, apart so tests can make them fail. */
open class FileOps {
    open fun rename(from: File, to: File): Boolean = from.renameTo(to)
    open fun copy(from: File, to: File) {
        from.inputStream().use { input -> FileOutputStream(to).use { out -> input.copyTo(out); out.fd.sync() } }
    }
    open fun delete(file: File): Boolean = file.delete()
}

object PlainFiles {
    /** A half-written file's name: hidden, so galleries and file apps don't show it. */
    private val PASSING = Regex("\\.obsd-\\d+\\.part")
    fun passing(dir: File) = File(dir, ".obsd-${System.nanoTime()}.part")
    fun isPassing(f: File) = PASSING.matches(f.name)

    /** [name] without the characters the phone's storage refuses, and short enough for it (with room for " (99)"). */
    fun safeName(name: String): String {
        val clean = name.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_").trim().ifEmpty { "file" }
        val dot = clean.lastIndexOf('.').takeIf { it > 0 && clean.length - it <= 12 } ?: clean.length
        var base = clean.substring(0, dot)
        val ext = clean.substring(dot)
        while (base.isNotEmpty() && (base + ext).toByteArray().size > 240) base = base.dropLast(if (base.last().isLowSurrogate()) 2 else 1)
        return base + ext
    }

    /** [name], or "name (2)", "name (3)"… : the first that [taken] says is free. */
    fun freeName(name: String, taken: (String) -> Boolean): String {
        if (!taken(name)) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        var n = 2
        while (true) {
            val next = name.substring(0, dot) + " ($n)" + name.substring(dot)
            if (!taken(next)) return next
            n++
        }
    }

    private fun freeFile(dir: File, name: String) = File(dir, freeName(name) { File(dir, it).exists() })

    fun addressOf(file: File): String = file.toURI().toString()

    /** The file a file: address names; null for any other kind of address. */
    fun fileOf(address: String): File? = if (address.startsWith("file:")) runCatching { File(URI(address)) }.getOrNull() else null

    /**
     * Copies [src] into [dir] as [name] (or a free name like it): to a passing name first, then renamed, so a half-written
     * file never looks finished and no file is overwritten. Throws if it can't, leaving nothing behind.
     */
    fun write(src: File, dir: File, name: String, ops: FileOps = FileOps()): File {
        dir.mkdirs()
        check(dir.isDirectory) { "couldn't make the folder ${dir.name}" }
        val part = passing(dir)
        try {
            ops.copy(src, part)
            check(part.length() == src.length()) { "the copy came out short" }
            val dest = freeFile(dir, safeName(name))
            check(ops.rename(part, dest)) { "couldn't give the file its name" }
            return dest
        } finally {
            if (part.exists()) part.delete()
        }
    }

    /** Deletes a saved file (never a folder); true when it is gone. */
    fun delete(file: File): Boolean = !file.exists() || (file.isFile && file.delete())

    /** Gives [file] the name [name] (or a free one like it); the file as it is called now, unchanged if it couldn't be. */
    fun rename(file: File, name: String): File {
        val wanted = safeName(name)
        if (file.name == wanted) return file
        val dest = freeFile(file.parentFile ?: return file, wanted)
        return if (file.renameTo(dest)) dest else file
    }

    /**
     * Puts a new file in place of the one saved at [old] (empty: there was none), as [name]. The new one is saved under a
     * passing name first, so a failure leaves the old one as it was; only then the old one goes and the new one takes the
     * name. Null (the old one kept) if it couldn't be saved.
     */
    fun <A : Any> replace(old: String, name: String, save: (String) -> A?, delete: (String) -> Unit, rename: (A, String) -> A): A? {
        if (old.isEmpty()) return save(name)
        val dot = name.lastIndexOf('.')
        val passing = if (dot > 0) name.substring(0, dot) + " (saving)" + name.substring(dot) else "$name (saving)"
        val new = save(passing) ?: return null
        delete(old)
        return rename(new, name)
    }
}

/**
 * Moves every file in the [old] "OBS Director" folders (Movies, Music, Download) into [main], keeping its subfolder; a file
 * lying loose in one goes by its type. A file is renamed; if that can't be, copied, checked, and only then the original
 * deleted. Nothing is ever overwritten, a file that fails stays where it is, and only a folder that is truly empty goes.
 *
 * [savedAt] is which saved addresses stand for which file (canonical path), worked out before anything moves; [store] points
 * them at the new file and answers whether that was kept. [journal] holds the one move in hand, so that dying between the
 * move and the store is mended by the next run. [lock] is held for each file, so no save or delete runs beside it.
 */
class FolderMover(
    private val main: File,
    private val old: List<File>,
    private val journal: File,
    private val savedAt: Map<String, List<String>>,
    private val store: (addresses: List<String>, to: File) -> Boolean,
    private val lock: Any = Any(),
    private val log: (String) -> Unit = {},
    private val ops: FileOps = FileOps(),
    private val goOn: () -> Boolean = { true },
    /** told of each file that has moved, renamed or copied */
    private val onMoved: (from: File, to: File) -> Unit = { _, _ -> },
) {
    /** [moved] files, [failed] ones left where they were, and every old and new path ([touched]) for the Gallery to look at. */
    data class Result(val moved: Int, val failed: Int, val touched: List<String>)

    private var moved = 0
    private var failed = 0
    private val touched = ArrayList<String>()
    /** a new address couldn't be kept: stop, so the journal still names that file next time */
    private var stop = false

    fun run(): Result {
        synchronized(lock) {
            mend()
            // copies a run that died left half written: the originals are still where they were
            if (!stop) main.walkBottomUp().filter { it.isFile && PlainFiles.isPassing(it) }.forEach { it.delete() }
        }
        for (base in old) {
            if (stop || !base.isDirectory || same(base, main)) continue
            for (file in base.walkTopDown().filter { it.isFile && !leftAlone(it) }.toList()) {
                synchronized(lock) { if (!stop && goOn()) move(base, file) }
            }
            synchronized(lock) {
                // File.delete takes a folder only when it is empty
                base.walkBottomUp().filter { it.isDirectory }.toList().forEach { it.delete() }
            }
        }
        return Result(moved, failed, touched)
    }

    /** Android's own unfinished and thrown-away files, its "don't look here" mark, and half-written copies. */
    private fun leftAlone(f: File) = f.name.startsWith(".pending-") || f.name.startsWith(".trashed-") || f.name == ".nomedia" || PlainFiles.isPassing(f)

    private fun same(a: File, b: File) = runCatching { a.canonicalPath == b.canonicalPath }.getOrDefault(true)

    /** The folder in [main] for [file] from [base]: its own subfolder, or for a loose file the one for its type. */
    private fun folderFor(base: File, file: File): File {
        val sub = file.parentFile?.relativeTo(base)?.path.orEmpty()
        if (sub.isNotEmpty()) return File(main, sub)
        val ext = file.extension.lowercase()
        val byType = when {
            file.name.startsWith("OBS-Director-log-") -> "Logs"
            ext in SOUND -> "Clips"
            ext in VIDEO -> "Videos"
            ext in LISTS -> "Clip lists"
            else -> null
        }
        return if (byType == null) main else File(main, byType)
    }

    private fun move(base: File, file: File) {
        if (!file.isFile) return
        var dest: File? = null
        try {
            val dir = folderFor(base, file)
            dir.mkdirs()
            check(dir.isDirectory) { "couldn't make the folder ${dir.name}" }
            val to = File(dir, PlainFiles.freeName(file.name) { File(dir, it).exists() })
            val addresses = savedAt[file.canonicalPath].orEmpty()
            note(file, to, addresses)
            if (!ops.rename(file, to)) copyOver(file, to)
            dest = to
            moved++
            onMoved(file, to)
            touched += file.path
            touched += to.path
            if (addresses.isNotEmpty() && !store(addresses, to)) { stop = true; log("Moved ${file.name}, but couldn't keep its new place yet."); return }
        } catch (e: Exception) {
            if (dest == null) { failed++; log("Couldn't move ${file.name}: ${e.message}. It stays where it is.") }
            else { stop = true; log("Moved ${file.name}, but couldn't keep its new place yet: ${e.message}") ; return }
        }
        journal.delete()
    }

    private fun copyOver(file: File, to: File) {
        val part = PlainFiles.passing(to.parentFile!!)
        try {
            ops.copy(file, part)
            check(part.length() == file.length()) { "the copy came out short" }
            part.setLastModified(file.lastModified())
            check(!to.exists() && ops.rename(part, to)) { "couldn't give the copy its name" }
            // the original goes only now; if it can't, the copy goes instead, so there are never two
            if (!ops.delete(file)) { to.delete(); error("couldn't remove the original") }
        } finally {
            if (part.exists()) part.delete()
        }
    }

    /** The move in hand: from, to, then the saved addresses that stand for it. */
    private fun note(from: File, to: File, addresses: List<String>) {
        journal.parentFile?.mkdirs()
        val beside = File(journal.path + ".new")
        beside.writeText((listOf(from.path, to.path) + addresses).joinToString("\n"))
        check(beside.renameTo(journal)) { "couldn't write the move's note" }
    }

    /** Dying between move and store: the journal still names the file, so its saved addresses are pointed at it now. */
    private fun mend() {
        val lines = runCatching { journal.readLines() }.getOrNull() ?: return
        if (lines.size >= 2) {
            val from = File(lines[0])
            val to = File(lines[1])
            val addresses = lines.drop(2)
            // died after copying, before deleting: the two are the same byte for byte, so the original can go
            val done = to.isFile && (!from.exists() || (from.isFile && sameBytes(from, to) && ops.delete(from)))
            if (done) {
                touched += from.path
                touched += to.path
                moved++
                onMoved(from, to)
                if (addresses.isNotEmpty() && !store(addresses, to)) { stop = true; return }
            }
        }
        journal.delete()
    }

    private fun sameBytes(a: File, b: File): Boolean = runCatching {
        a.length() == b.length() && a.inputStream().buffered().use { x -> b.inputStream().buffered().use { y ->
            var equal = true
            while (equal) { val n = x.read(); equal = n == y.read(); if (n < 0) break }
            equal
        } }
    }.getOrDefault(false)

    private companion object {
        val SOUND = setOf("m4a", "aac", "mp3", "wav", "ogg", "opus", "flac")
        val VIDEO = setOf("mp4", "mkv", "mov", "webm", "m4v", "3gp")
        val LISTS = setOf("edl", "csv", "xml", "fcpxml", "txt")
    }
}
