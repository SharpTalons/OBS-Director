package dev.sharptalons.obsdirector.core

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import dev.sharptalons.obsdirector.audio.ClipAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Files that leave the app on purpose. Nothing is copied into the phone's shared storage by
 * itself: a clip appears in the file manager (OBS Director › Clips) only when the person picks
 * Save to phone in the share sheet ([ShareOut]), cut from the clip as it is now, edits included.
 */
object Exports {
    const val FOLDER = "Music/OBS Director"

    /** A file name from the clip's name: "2026-11-28 19-02-11 clip 2 – Choir intro". */
    fun clipFileName(r: Recording, c: Clip): String {
        val base = c.fullName() ?: "${r.file.substringBeforeLast('.')} clip ${Director.tc(c.startMs).replace(':', '-')}"
        return base.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(120)
    }

    /**
     * Versions before this one copied every clip and saved recording into Music › OBS Director by
     * themselves. Those copies are removed, once, using the list that feature kept; files the
     * person exported afterwards are never in that list. [then] runs when that is done.
     */
    fun removeOldCopies(context: Context, then: () -> Unit) {
        val index = File(context.filesDir, "library.json")
        if (!index.exists()) return then()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val uris = runCatching {
                Json { ignoreUnknownKeys = true }.decodeFromString<Map<String, Map<String, String>>>(index.readText()).values.mapNotNull { it["uri"] }
            }.getOrDefault(emptyList())
            var left = 0
            for (u in uris) if (synchronized(SavedFiles.lock) { runCatching { context.contentResolver.delete(Uri.parse(u), null, null) }.getOrDefault(0) } == 0) left++
            AppLog.i("store", "Removed ${uris.size - left} files the automatic copy had put in $FOLDER.")
            index.delete()
            then()
        }
    }
}
