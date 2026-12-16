package dev.sharptalons.obsdirector.core

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.LabeledIntent
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import dev.sharptalons.obsdirector.R
import java.io.File

/**
 * Sends a file out of the app with Android's share sheet. Its first target is the app's own
 * **Save to phone**, which copies the file into the phone's storage: audio into Music › OBS
 * Director, anything else into Download › OBS Director. The file is always made fresh just before,
 * so what's shared or saved is the clip as it is now, edits included.
 */
object ShareOut {
    const val EXTRA_NAME = "dev.sharptalons.obsdirector.NAME"

    fun open(context: Context, file: File, mime: String, title: String, subject: String? = null) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (subject != null) send.putExtra(Intent.EXTRA_SUBJECT, subject)
        val save = Intent(context, dev.sharptalons.obsdirector.SaveToPhoneActivity::class.java).setAction(Intent.ACTION_SEND)
            .setType(mime).putExtra(Intent.EXTRA_STREAM, uri).putExtra(EXTRA_NAME, file.name)
        val chooser = Intent.createChooser(send, title)
            .putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(LabeledIntent(save, context.packageName, "Save to phone", R.mipmap.ic_launcher)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        dev.sharptalons.obsdirector.MainIntents.openElsewhere(context, chooser)
    }

    /** Where [mime] goes on the phone, as the person sees it. */
    fun placeFor(mime: String) = if (mime.startsWith("audio/")) "Music › OBS Director" else "Download › OBS Director"

    /** Copies [uri] (one of this app's own shared files) into the phone's storage. Returns false if it couldn't. */
    fun saveToPhone(context: Context, uri: Uri, name: String, mime: String): Boolean {
        val audio = mime.startsWith("audio/")
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, if (audio) Exports.FOLDER else "Download/OBS Director")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val target = runCatching {
            resolver.insert(if (audio) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        }.getOrNull() ?: return false
        val ok = runCatching {
            resolver.openInputStream(uri)?.use { input -> resolver.openOutputStream(target)?.use { input.copyTo(it); true } } ?: false
        }.getOrDefault(false)
        if (!ok) { runCatching { resolver.delete(target, null, null) }; return false }
        runCatching { resolver.update(target, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) }
        return true
    }
}
