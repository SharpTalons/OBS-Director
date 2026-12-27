package dev.sharptalons.obsdirector.core

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Files the person saves from the app all go in one folder called OBS Director, in subfolders:
 * Videos, Clips, Sessions, Clip lists, Clip Studio, Logs and Backup (the restore file, written by the app itself), each made when first needed. The app's
 * own working files (sound being recorded, videos being downloaded) stay in its private storage and
 * never show here.
 *
 * The folder is at the top of the phone's storage once the person allows it (all files access; on
 * Android 10 the storage permission). Without that it is Download › OBS Director, sound and video
 * too. A folder the person chose in Settings › Files (the system's folder picker) wins over both.
 *
 * What [save] hands back is a file: address in the main folder, a content: address in Download, or
 * a document address in the chosen folder. A file: address is for keeping and for [delete] and
 * [replace] only: never put it in an Intent (Android throws FileUriExposedException).
 */
object SavedFiles {
    const val MAIN = "OBS Director"
    const val VIDEOS = "Videos"
    const val CLIPS = "Clips"
    const val SESSIONS = "Sessions"
    const val LISTS = "Clip lists"
    const val STUDIO = "Clip Studio"
    const val LOGS = "Logs"
    const val BACKUP = "Backup"

    /** Held by every save, replace and delete, and by [FolderMove] for each file it moves. */
    val lock = Any()

    /** The restore files' own: writing them never makes a save of a clip or video wait. */
    private val backupLock = Any()

    /** files moved into the main folder this run of the app: old path -> new file */
    private val moved = ConcurrentHashMap<String, File>()
    /** the paths behind the Download addresses handed out this run of the app */
    private val paths = ConcurrentHashMap<String, String>()

    /** Whether the app may write at the top of the phone's storage. */
    fun hasAccess(context: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    fun storageRoot(): File = Environment.getExternalStorageDirectory()

    fun mainFolder(): File = File(storageRoot(), MAIN)

    private fun places(context: Context) = savePlaces(Prefs.settings.value.filesTree.isNotEmpty(), hasAccess(context))

    /** The OBS Director folder of [place], in words. */
    private fun folderWords(place: Place): String = when (place) {
        Place.MAIN -> "Phone storage › $MAIN"
        Place.DOWNLOAD -> "Download › $MAIN"
        Place.CHOSEN -> {
            val id = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(Prefs.settings.value.filesTree)) }.getOrNull()
            // "primary:Documents" -> "Documents › OBS Director"
            if (id == null) "The folder you chose › $MAIN" else id.substringAfter(':').ifBlank { "Phone storage" }.replace("/", " › ") + " › $MAIN"
        }
    }

    private fun subWords(place: Place, sub: String) = if (place == Place.MAIN) "$MAIN › $sub" else folderWords(place) + " › $sub"

    /** Where a file for [sub] would go now, in words, for the screens: "OBS Director › Videos". */
    fun where(context: Context, sub: String): String = subWords(places(context).first(), sub)

    /** Where the file saved at [address] really is, in words. */
    fun wordsFor(context: Context, address: String, sub: String): String = when {
        address.startsWith("file:") -> subWords(Place.MAIN, sub)
        runCatching { DocumentsContract.isDocumentUri(context, Uri.parse(address)) }.getOrDefault(false) -> subWords(Place.CHOSEN, sub)
        else -> subWords(Place.DOWNLOAD, sub)
    }

    /** A saved file that is still there: where it is in words, its name at the end, and its size. */
    data class There(val words: String, val bytes: Long)

    /**
     * The file at [path] in words, folders and name ("Phone storage › OBS Director › Videos › a.mp4"); one whose place
     * can't be told as a path under [root] is said by its [folder]'s words and its [name].
     */
    internal fun placeWords(root: String, path: String?, folder: String, name: String): String =
        if (path != null && path.startsWith("$root/")) "Phone storage › " + path.removePrefix("$root/").replace("/", " › ")
        else "$folder › $name"

    /** The file saved at [address] ([sub] its kind), or null when it is no longer there. Reads the phone: not on the main thread. */
    fun placeOf(context: Context, address: String, sub: String): There? = runCatching {
        val now = current(address)
        val file = PlainFiles.fileOf(now)
        if (file != null) {
            if (!file.isFile) return null
            There(placeWords(storageRoot().path, file.path, wordsFor(context, now, sub), file.name), file.length())
        } else {
            val u = Uri.parse(now)
            val bytes = context.contentResolver.openFileDescriptor(u, "r")?.use { it.statSize } ?: return null
            val name = context.contentResolver.query(u, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: return null
            There(placeWords(storageRoot().path, pathOf(context, now), wordsFor(context, now, sub), name), bytes)
        }
    }.getOrNull()

    /** The folder files are saved in now, in words, for Settings and Files. */
    fun chosenFolder(context: Context): String = folderWords(places(context).first())

    /** Keeps the folder chosen in the system's picker (the permission lasts across restarts). */
    fun choose(context: Context, tree: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(tree,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        Prefs.update { it.copy(filesTree = tree.toString()) }
    }

    /** Back to the main folder (or Download); what older versions left elsewhere moves in too. */
    fun forget(context: Context) {
        Prefs.update { it.copy(filesTree = "") }
        FolderMove.start(context)
    }

    /**
     * Copies [src] into OBS Director › [sub] as [name] (never over another file); the address it was
     * saved at ([wordsFor] says where that is), or null if it couldn't be saved.
     */
    fun save(context: Context, src: File, sub: String, name: String, mime: String): Uri? = synchronized(lock) {
        for (place in places(context)) {
            val uri = runCatching {
                when (place) {
                    Place.CHOSEN -> saveToTree(context, Uri.parse(Prefs.settings.value.filesTree), src, sub, name, mime)
                    Place.MAIN -> saveToMain(context, src, sub, name, mime)
                    Place.DOWNLOAD -> saveToDownload(context, src, sub, name, mime)
                }
            }.onFailure { AppLog.w("files", "Couldn't save $name to ${subWords(place, sub)}: ${it.message}") }.getOrNull()
            if (uri != null) return uri
            AppLog.w("files", "Not saved to ${subWords(place, sub)}.")
        }
        null
    }

    /** Puts [src] in OBS Director › [sub] in place of the file saved at [old]: [PlainFiles.replace]. */
    fun replace(context: Context, old: String, src: File, sub: String, name: String, mime: String): Uri? = synchronized(lock) {
        PlainFiles.replace(old, name, save = { save(context, src, sub, it, mime) }, delete = { delete(context, it) },
            rename = { uri, to -> rename(context, uri, to) })
    }

    /** Gives the file saved at [uri] the name [name]; its address after. */
    private fun rename(context: Context, uri: Uri, name: String): Uri = runCatching {
        val file = PlainFiles.fileOf(uri.toString())
        when {
            file != null -> {
                val now = PlainFiles.rename(file, name)
                scan(context, listOf(file.path, now.path))
                Uri.parse(PlainFiles.addressOf(now))
            }
            DocumentsContract.isDocumentUri(context, uri) -> DocumentsContract.renameDocument(context.contentResolver, uri, name) ?: uri
            else -> { context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name) }, null, null); uri }
        }
    }.getOrElse { AppLog.w("files", "Couldn't rename a saved file: ${it.message}"); uri }

    /** Deletes a file saved with [save]. */
    fun delete(context: Context, uri: String) {
        if (uri.isEmpty()) return
        synchronized(lock) {
            val address = current(uri)
            runCatching {
                val file = PlainFiles.fileOf(address)
                val u = Uri.parse(address)
                when {
                    file != null -> { check(PlainFiles.delete(file)) { "${file.name} is still there" }; scan(context, listOf(file.path)) }
                    DocumentsContract.isDocumentUri(context, u) -> DocumentsContract.deleteDocument(context.contentResolver, u)
                    else -> context.contentResolver.delete(u, null, null)
                }
            }.onFailure { AppLog.w("files", "Couldn't delete a saved file: ${it.message}") }
        }
    }

    /** [address], or where its file is now if it was moved to the main folder while someone still held the old one. */
    fun current(address: String): String {
        val path = PlainFiles.fileOf(address)?.path ?: paths[address] ?: return address
        if (File(path).exists()) return address
        return moved[path]?.let(PlainFiles::addressOf) ?: address
    }

    /** [FolderMove] moved the file at [from] to [to]. */
    internal fun movedTo(from: String, to: File) { moved[from] = to }

    /** The file [address] stands for, if it can be told: a file: address, one in the media store, or a document on this phone. */
    @Suppress("DEPRECATION")
    fun pathOf(context: Context, address: String): String? = runCatching {
        PlainFiles.fileOf(address)?.path ?: Uri.parse(address).let { u ->
            when (u.authority) {
                MediaStore.AUTHORITY -> context.contentResolver.query(u, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                "com.android.externalstorage.documents" -> DocumentsContract.getDocumentId(u).takeIf { it.startsWith("primary:") }
                    ?.let { File(storageRoot(), it.substringAfter(':')).path }
                else -> null
            }
        }
    }.getOrNull()

    /** The names already in OBS Director › [sub], where the next file would go (lower case). */
    fun takenNames(context: Context, sub: String): Set<String> = runCatching {
        val names = when (places(context).first()) {
            Place.MAIN -> File(mainFolder(), sub).list()?.toList().orEmpty()
            Place.DOWNLOAD -> downloadNames(context, sub)
            Place.CHOSEN -> treeNames(context, Uri.parse(Prefs.settings.value.filesTree), sub)
        }
        names.map { it.lowercase() }.toSet()
    }.getOrDefault(emptySet())

    /** The saved file at [address], to read. */
    fun open(context: Context, address: String): java.io.InputStream? = current(address).let { now ->
        PlainFiles.fileOf(now)?.inputStream() ?: context.contentResolver.openInputStream(Uri.parse(now))
    }

    /**
     * The videos in OBS Director › Videos, in every place this app can read with what it is already allowed: the folder at
     * the top of the storage, its own files in Download, the folder the person chose.
     */
    fun videosThere(context: Context): List<PhoneVideos.Unlisted> = places(context).flatMap { place ->
        runCatching {
            when (place) {
                Place.MAIN -> File(mainFolder(), VIDEOS).listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".mp4", true) && it.length() > 0 }
                    .map { PhoneVideos.Unlisted(PlainFiles.addressOf(it), it.name, it.length(), it.lastModified()) }
                Place.DOWNLOAD -> rows(context, MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    "${MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf("Download/$MAIN/$VIDEOS/"),
                    MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED,
                    { id -> android.content.ContentUris.withAppendedId(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), id.toLong()) }, 1000)
                Place.CHOSEN -> {
                    val tree = Uri.parse(Prefs.settings.value.filesTree)
                    val top = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                    val dir = child(context, tree, top, MAIN)?.let { child(context, tree, it, VIDEOS) } ?: return@runCatching emptyList()
                    rows(context, DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(dir)), null, null,
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_SIZE,
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED, { id -> DocumentsContract.buildDocumentUriUsingTree(tree, id) }, 1)
                }
            }
        }.getOrDefault(emptyList())
    }.distinctBy { it.name to it.bytes }

    private fun rows(context: Context, from: Uri, where: String?, args: Array<String>?, id: String, name: String, size: String, date: String,
                     uri: (String) -> Uri, toMs: Long): List<PhoneVideos.Unlisted> {
        val out = ArrayList<PhoneVideos.Unlisted>()
        context.contentResolver.query(from, arrayOf(id, name, size, date), where, args, null)?.use { c ->
            while (c.moveToNext()) {
                val n = c.getString(1) ?: continue
                if (n.endsWith(".mp4", true) && c.getLong(2) > 0) out += PhoneVideos.Unlisted(uri(c.getString(0)).toString(), n, c.getLong(2), c.getLong(3) * toMs)
            }
        }
        return out
    }

    fun scan(context: Context, paths: List<String>) {
        if (paths.isNotEmpty()) runCatching { MediaScannerConnection.scanFile(context.applicationContext, paths.toTypedArray(), null, null) }
    }

    private fun saveToMain(context: Context, src: File, sub: String, name: String, mime: String): Uri {
        val file = PlainFiles.write(src, File(mainFolder(), sub), name)
        runCatching { MediaScannerConnection.scanFile(context.applicationContext, arrayOf(file.path), arrayOf(mime), null) }
        return Uri.parse(PlainFiles.addressOf(file))
    }

    /** this app's own files in Download › OBS Director › [sub] */
    private fun downloadNames(context: Context, sub: String): List<String> {
        val names = ArrayList<String>()
        context.contentResolver.query(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf("Download/$MAIN/$sub/"), null)?.use { c ->
            while (c.moveToNext()) c.getString(0)?.let { names += it }
        }
        return names
    }

    private fun saveToDownload(context: Context, src: File, sub: String, name: String, mime: String): Uri? {
        val taken = runCatching { downloadNames(context, sub).map { it.lowercase() }.toSet() }.getOrDefault(emptySet())
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, PlainFiles.freeName(PlainFiles.safeName(name)) { it.lowercase() in taken })
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/$MAIN/$sub")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: return null
        try {
            resolver.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out) } } ?: error("no stream")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            pathOf(context, uri.toString())?.let { paths[uri.toString()] = it }
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    private fun treeNames(context: Context, tree: Uri, sub: String): List<String> {
        val top = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val dir = child(context, tree, top, MAIN)?.let { child(context, tree, it, sub) } ?: return emptyList()
        val names = ArrayList<String>()
        context.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(dir)),
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) c.getString(0)?.let { names += it }
        }
        return names
    }

    private fun saveToTree(context: Context, tree: Uri, src: File, sub: String, name: String, mime: String): Uri? {
        val resolver = context.contentResolver
        val top = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val app = child(context, tree, top, "OBS Director") ?: DocumentsContract.createDocument(resolver, top,
            DocumentsContract.Document.MIME_TYPE_DIR, "OBS Director") ?: return null
        val dir = child(context, tree, app, sub) ?: DocumentsContract.createDocument(resolver, app,
            DocumentsContract.Document.MIME_TYPE_DIR, sub) ?: return null
        val doc = DocumentsContract.createDocument(resolver, dir, mime, name) ?: return null
        try {
            resolver.openOutputStream(doc)?.use { out -> src.inputStream().use { it.copyTo(out) } } ?: error("no stream")
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, doc) }
            throw e
        }
        return doc
    }

    /** The [sub] folder in every place this app can use now, the one files go to first. */
    fun shelves(context: Context, sub: String): List<Shelf> = places(context).map { place ->
        when (place) {
            Place.MAIN -> FileShelf(File(mainFolder(), sub))
            Place.DOWNLOAD -> downloadShelf(context, sub)
            Place.CHOSEN -> treeShelf(context, Uri.parse(Prefs.settings.value.filesTree), sub)
        }
    }

    /** A new file is written whole under another name, and only then takes the old one's. */
    private fun beside(name: String) = name.removeSuffix(".zip") + " (writing).zip"

    /** this app's own files in Download › OBS Director › [sub] */
    private fun downloadShelf(context: Context, sub: String) = object : Shelf {
        override val id = "download/$sub"
        val resolver = context.contentResolver
        val all = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        fun uris(name: String): List<Uri> = ArrayList<Uri>().also { out ->
            resolver.query(all, arrayOf(MediaStore.MediaColumns._ID), "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                arrayOf("Download/$MAIN/$sub/", name), null)?.use { c -> while (c.moveToNext()) out += android.content.ContentUris.withAppendedId(all, c.getLong(0)) }
        }
        override fun names() = downloadNames(context, sub)
        override fun stamp(name: String) = uris(name).firstOrNull()?.let { stampOf(context, it, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED) }
        override fun read(name: String) = uris(name).firstOrNull()?.let { u -> resolver.openInputStream(u)?.use { it.readAtMost(RestoreFile.MOST_BYTES.toInt()) } }
        override fun write(name: String, bytes: ByteArray): Boolean = synchronized(backupLock) {
            uris(beside(name)).forEach { resolver.delete(it, null, null) }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, beside(name))
                put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/$MAIN/$sub")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(all, values) ?: return false
            try {
                resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("no stream")
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            delete(name)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name) }, null, null) > 0
        }
        override fun delete(name: String) { uris(name).forEach { resolver.delete(it, null, null) } }
    }

    private fun stampOf(context: Context, uri: Uri, size: String, date: String): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(size, date), null, null, null)?.use { c -> if (c.moveToFirst()) "${c.getLong(0)}:${c.getLong(1)}" else null }
    }.getOrNull()

    private fun treeShelf(context: Context, tree: Uri, sub: String) = object : Shelf {
        override val id = "$tree/$sub"
        val resolver = context.contentResolver
        fun top() = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        fun dir() = child(context, tree, top(), MAIN)?.let { child(context, tree, it, sub) }
        fun file(name: String) = dir()?.let { child(context, tree, it, name) }
        override fun names() = treeNames(context, tree, sub)
        override fun stamp(name: String) = file(name)?.let { stampOf(context, it, DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED) }
        override fun read(name: String) = file(name)?.let { u -> resolver.openInputStream(u)?.use { it.readAtMost(RestoreFile.MOST_BYTES.toInt()) } }
        override fun write(name: String, bytes: ByteArray): Boolean = synchronized(backupLock) {
            val folder = DocumentsContract.Document.MIME_TYPE_DIR
            val app = child(context, tree, top(), MAIN) ?: DocumentsContract.createDocument(resolver, top(), folder, MAIN) ?: return false
            val dir = child(context, tree, app, sub) ?: DocumentsContract.createDocument(resolver, app, folder, sub) ?: return false
            child(context, tree, dir, beside(name))?.let { DocumentsContract.deleteDocument(resolver, it) }
            val doc = DocumentsContract.createDocument(resolver, dir, "application/zip", beside(name)) ?: return false
            try {
                resolver.openOutputStream(doc)?.use { it.write(bytes) } ?: error("no stream")
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(resolver, doc) }
                throw e
            }
            delete(name)
            DocumentsContract.renameDocument(resolver, doc, name) != null
        }
        override fun delete(name: String) { file(name)?.let { DocumentsContract.deleteDocument(resolver, it) } }
    }

    /** The document called [name] inside [parent], if there is one. */
    private fun child(context: Context, tree: Uri, parent: Uri, name: String): Uri? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(parent))
        context.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) if (c.getString(1) == name) return DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
        }
        return null
    }
}
