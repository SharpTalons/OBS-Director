package dev.sharptalons.obsdirector.core

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File

/**
 * Files the person saves from the app all go in one folder called OBS Director, in subfolders:
 * Videos, Clips, Sessions, Clip lists and Clip Studio. The app's own working files (sound being
 * recorded, videos being downloaded) stay in its private storage and never show here.
 *
 * Android 10 and later don't let an app write at the top of the phone's storage by itself, so:
 * once the person chooses a folder (Settings › Files, the system's folder picker), files go into
 * an OBS Director folder there. Until then they go to Movies › OBS Director (videos), Music ›
 * OBS Director (sound) or Download › OBS Director (anything else), which every gallery and file
 * app can see.
 */
object SavedFiles {
    const val VIDEOS = "Videos"
    const val CLIPS = "Clips"
    const val SESSIONS = "Sessions"
    const val LISTS = "Clip lists"
    const val STUDIO = "Clip Studio"
    const val LOGS = "Logs"

    /** Where [sub] is, in words, for the screens: "OBS Director › Videos". */
    fun where(sub: String): String = "OBS Director › $sub"

    /** The folder the person chose, in words, for Settings › Files. */
    fun chosenFolder(context: Context): String {
        val tree = Prefs.settings.value.filesTree
        if (tree.isEmpty()) return "Movies and Music › OBS Director"
        val id = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(tree)) }.getOrNull() ?: return "The folder you chose"
        // "primary:Documents" -> "Documents › OBS Director"
        val path = id.substringAfter(':').ifBlank { "Phone storage" }.replace("/", " › ")
        return "$path › OBS Director"
    }

    /** Keeps the folder chosen in the system's picker (the permission lasts across restarts). */
    fun choose(context: Context, tree: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(tree,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        Prefs.update { it.copy(filesTree = tree.toString()) }
    }

    fun forget() = Prefs.update { it.copy(filesTree = "") }

    /**
     * Copies [src] into OBS Director › [sub] as [name]; the content address it was saved at, or
     * null if it couldn't be saved.
     */
    fun save(context: Context, src: File, sub: String, name: String, mime: String): Uri? {
        val tree = Prefs.settings.value.filesTree
        if (tree.isNotEmpty()) {
            val uri = runCatching { saveToTree(context, Uri.parse(tree), src, sub, name, mime) }.getOrNull()
            if (uri != null) return uri
            AppLog.w("files", "Couldn't write to the chosen folder; saving to the phone's media folders instead.")
        }
        return runCatching { saveToMedia(context, src, sub, name, mime) }.getOrNull()
    }

    /**
     * Puts [src] in OBS Director › [sub] in place of the file saved at [old] (empty: there was none), as [name]. The new one is
     * saved first under a passing name, so a failure leaves the old one as it was; only then the old one goes and the new one
     * takes the name (one file, no "(1)"). The new one's address, or null (the old one kept) if it couldn't be saved.
     */
    fun replace(context: Context, old: String, src: File, sub: String, name: String, mime: String): Uri? {
        if (old.isEmpty()) return save(context, src, sub, name, mime)
        val dot = name.lastIndexOf('.')
        val passing = if (dot > 0) name.substring(0, dot) + " (saving)" + name.substring(dot) else "$name (saving)"
        val uri = save(context, src, sub, passing, mime) ?: return null
        delete(context, old)
        return rename(context, uri, name)
    }

    /** Gives the file saved at [uri] the name [name]; its address after (the same unless the folder says otherwise). */
    private fun rename(context: Context, uri: Uri, name: String): Uri = runCatching {
        if (DocumentsContract.isDocumentUri(context, uri)) DocumentsContract.renameDocument(context.contentResolver, uri, name) ?: uri
        else { context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name) }, null, null); uri }
    }.getOrElse { AppLog.w("files", "Couldn't rename a saved file: ${it.message}"); uri }

    /** Deletes a file saved with [save]. */
    fun delete(context: Context, uri: String) {
        if (uri.isEmpty()) return
        val u = Uri.parse(uri)
        runCatching {
            if (DocumentsContract.isDocumentUri(context, u)) DocumentsContract.deleteDocument(context.contentResolver, u)
            else context.contentResolver.delete(u, null, null)
        }.onFailure { AppLog.w("files", "Couldn't delete a saved file: ${it.message}") }
    }

    private fun saveToMedia(context: Context, src: File, sub: String, name: String, mime: String): Uri? {
        val (collection, root) = when {
            mime.startsWith("video/") -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Movies"
            mime.startsWith("audio/") -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Music"
            else -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Download"
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$root/OBS Director/$sub")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(collection, values) ?: return null
        try {
            resolver.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out) } } ?: error("no stream")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    private fun saveToTree(context: Context, tree: Uri, src: File, sub: String, name: String, mime: String): Uri? {
        val resolver = context.contentResolver
        val top = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val app = child(context, tree, top, "OBS Director") ?: DocumentsContract.createDocument(resolver, top,
            DocumentsContract.Document.MIME_TYPE_DIR, "OBS Director") ?: return null
        val dir = child(context, tree, app, sub) ?: DocumentsContract.createDocument(resolver, app,
            DocumentsContract.Document.MIME_TYPE_DIR, sub) ?: return null
        val doc = DocumentsContract.createDocument(resolver, dir, mime, name) ?: return null
        resolver.openOutputStream(doc)?.use { out -> src.inputStream().use { it.copyTo(out) } } ?: return null
        return doc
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
