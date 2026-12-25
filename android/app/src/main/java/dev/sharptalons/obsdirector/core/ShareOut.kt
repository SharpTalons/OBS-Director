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
        /* a file outside the folders in share_paths.xml can't be shared: say so, never crash */
        val uri = try {
            FileProvider.getUriForFile(context, "${context.packageName}.share", file)
        } catch (e: IllegalArgumentException) {
            AppLog.e("share", "Couldn't share ${file.name}: ${e.message}")
            Director.toast("Couldn't share this file. Settings › Troubleshooting has the log.")
            return
        }
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (subject != null) send.putExtra(Intent.EXTRA_SUBJECT, subject)
        val save = Intent(context, dev.sharptalons.obsdirector.SaveToPhoneActivity::class.java).setAction(Intent.ACTION_SEND)
            .setType(mime).putExtra(Intent.EXTRA_STREAM, uri).putExtra(EXTRA_NAME, file.name)
        val chooser = Intent.createChooser(send, title)
            .putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(LabeledIntent(save, context.packageName, "Save to phone storage", R.mipmap.ic_launcher)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        dev.sharptalons.obsdirector.MainIntents.openElsewhere(context, chooser)
    }

    /** Which OBS Director subfolder [mime] goes in: sound to Clips, clip lists to Clip lists, videos to Videos, logs to Logs. */
    private fun subFor(mime: String, name: String) = when {
        mime.startsWith("audio/") -> SavedFiles.CLIPS
        mime.startsWith("video/") -> SavedFiles.VIDEOS
        name.startsWith("OBS-Director-log-") -> SavedFiles.LOGS
        listOf(".edl", ".csv", ".xml", ".fcpxml").any { name.endsWith(it, true) } || mime.startsWith("text/") -> SavedFiles.LISTS
        else -> SavedFiles.CLIPS
    }

    /** Where [mime] goes on the phone, as the person sees it. */
    fun placeFor(mime: String, name: String = "") = SavedFiles.where(subFor(mime, name))

    /** Copies [uri] (one of this app's own shared files) into OBS Director on the phone. Returns false if it couldn't. */
    fun saveToPhone(context: Context, uri: Uri, name: String, mime: String): Boolean {
        val tmp = File(context.cacheDir, "save-" + System.nanoTime())
        return try {
            val copied = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) }; true } ?: false
            }.getOrDefault(false)
            copied && SavedFiles.save(context, tmp, subFor(mime, name), name, mime) != null
        } finally {
            tmp.delete()
        }
    }
}
