package dev.sharptalons.obsdirector.core

import android.content.Context
import android.content.Intent
import android.content.pm.LabeledIntent
import android.net.Uri
import androidx.core.content.FileProvider
import dev.sharptalons.obsdirector.R
import java.io.File

/**
 * Sends a file out of the app with Android's share sheet. Its first target is the app's own
 * **Save to phone**, which copies the file into its subfolder of the OBS Director folder
 * ([SavedFiles]). The file is always made fresh just before,
 * so what's shared or saved is the clip as it is now, edits included.
 */
object ShareOut {
    const val EXTRA_NAME = "dev.sharptalons.obsdirector.NAME"
    /** the clip whose sound is shared and how it was cut ([SavedClips]), so Save to phone can note where it went */
    const val EXTRA_CLIP = "dev.sharptalons.obsdirector.CLIP"
    const val EXTRA_CUT = "dev.sharptalons.obsdirector.CUT"

    /** [note]: a clip's note, sent as words along with the file. Save to phone storage takes the file only. */
    fun open(context: Context, file: File, mime: String, title: String, subject: String? = null, clip: String? = null, cut: String = "", note: String? = null) {
        val chooser = chooser(context, file, mime, title, subject, clip, cut, note) ?: return
        dev.sharptalons.obsdirector.MainIntents.openElsewhere(context, chooser)
    }

    /** What [open] opens, for a notification to open later; null (and said) when the file can't be shared. */
    fun chooser(context: Context, file: File, mime: String, title: String, subject: String? = null, clip: String? = null, cut: String = "", note: String? = null): Intent? {
        /* a file outside the folders in share_paths.xml can't be shared: say so, never crash */
        val uri = try {
            FileProvider.getUriForFile(context, "${context.packageName}.share", file)
        } catch (e: IllegalArgumentException) {
            AppLog.e("share", "Couldn't share ${file.name}: ${e.message}")
            Director.toast("Couldn't share this file. Settings › Help and about has the log.")
            return null
        }
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (subject != null) send.putExtra(Intent.EXTRA_SUBJECT, subject)
        if (note != null) send.putExtra(Intent.EXTRA_TEXT, note)
        val save = Intent(context, dev.sharptalons.obsdirector.SaveToPhoneActivity::class.java).setAction(Intent.ACTION_SEND)
            .setType(mime).putExtra(Intent.EXTRA_STREAM, uri).putExtra(EXTRA_NAME, file.name)
        if (clip != null) save.putExtra(EXTRA_CLIP, clip).putExtra(EXTRA_CUT, cut)
        return Intent.createChooser(send, title)
            .putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(LabeledIntent(save, context.packageName, "Save to phone storage", R.mipmap.ic_launcher)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Shares a video saved where only its content: address reaches it (OBS Director › Videos in Download or a chosen folder). */
    fun openSaved(context: Context, address: Uri, title: String, note: String? = null, subject: String? = null) {
        val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, address)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (subject != null) send.putExtra(Intent.EXTRA_SUBJECT, subject)
        if (note != null) send.putExtra(Intent.EXTRA_TEXT, note)
        dev.sharptalons.obsdirector.MainIntents.openElsewhere(context, Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /**
     * Which OBS Director subfolder a shared file goes in: a session's own sound (shared from the app's "aac" folder) to
     * Sessions, other sound to Clips, clip lists to Clip lists, videos to Videos, logs to Logs.
     */
    internal fun subFor(mime: String, name: String, from: String = "") = when {
        mime.startsWith("audio/") -> if (from == "aac") SavedFiles.SESSIONS else SavedFiles.CLIPS
        mime.startsWith("video/") -> SavedFiles.VIDEOS
        name.startsWith("OBS-Director-log-") -> SavedFiles.LOGS
        listOf(".edl", ".csv", ".xml", ".fcpxml").any { name.endsWith(it, true) } || mime.startsWith("text/") -> SavedFiles.LISTS
        else -> SavedFiles.CLIPS
    }

    /** Copies [uri] (one of this app's own shared files) into OBS Director on the phone. Where it went, in words; null if it couldn't. */
    fun saveToPhone(context: Context, uri: Uri, name: String, mime: String, clip: String? = null, cut: String = ""): String? {
        val tmp = File(context.cacheDir, "save-" + System.nanoTime())
        return try {
            val copied = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) }; true } ?: false
            }.getOrDefault(false)
            if (!copied) return null
            val sub = subFor(mime, name, uri.pathSegments.firstOrNull().orEmpty())
            synchronized(SavedFiles.lock) {
                SavedFiles.save(context, tmp, sub, name, mime)?.also { if (clip != null) SavedClips.remember(context, clip, it.toString(), cut) }
            }?.let { SavedFiles.wordsFor(context, it.toString(), sub) }
        } finally {
            tmp.delete()
        }
    }
}
