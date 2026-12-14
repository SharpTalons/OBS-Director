package dev.sharptalons.obsdirector.core

import androidx.core.net.toUri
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
 * itself: a clip appears in the file manager (Music › OBS Director) only when the person
 * exports it, cut from the clip as it is now, edits included.
 */
object Exports {
    const val FOLDER = "Music/OBS Director"

    /** A file name from the clip's name: "2026-11-28 19-02-11 clip 2 – Choir intro". */
    fun clipFileName(r: Recording, c: Clip): String {
        val base = c.fullName() ?: "${r.file.substringBeforeLast('.')} clip ${Director.tc(c.startMs).replace(':', '-')}"
        return base.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(120)
    }

    /**
     * Saves the clip as it is now into Music › OBS Director as an .m4a. Returns where it went, or
     * null when its sound isn't on the phone or couldn't be cut.
     */
    suspend fun saveToMusic(context: Context, r: Recording, c: Clip): Uri? = withContext(Dispatchers.IO) {
        val pieces = Director.clipAudio(r, c, (c.startMs - ClipAudio.SPARE_MS).coerceAtLeast(0), c.endMs + ClipAudio.SPARE_MS)
        if (pieces.isEmpty()) return@withContext null
        val tmp = File(context.cacheDir, "export-${c.id}.m4a")
        try {
            if (!ClipAudio.cut(pieces, c.startMs, c.endMs, tmp)) return@withContext null
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, clipFileName(r, c) + ".m4a")
                put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = runCatching { resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull() ?: return@withContext null
            val ok = runCatching { resolver.openOutputStream(uri)?.use { out -> tmp.inputStream().use { it.copyTo(out) }; true } ?: false }.getOrDefault(false)
            if (!ok) { runCatching { resolver.delete(uri, null, null) }; return@withContext null }
            runCatching { resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) }
            uri
        } finally {
            tmp.delete()
        }
    }

    /**
     * Versions before this one copied every clip and saved recording into Music › OBS Director by
     * themselves. Those copies are removed, once, using the list that feature kept; files the
     * person exported afterwards are never in that list.
     */
    fun removeOldCopies(context: Context) {
        val index = File(context.filesDir, "library.json")
        if (!index.exists()) return
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val uris = runCatching {
                Json { ignoreUnknownKeys = true }.decodeFromString<Map<String, Map<String, String>>>(index.readText()).values.mapNotNull { it["uri"] }
            }.getOrDefault(emptyList())
            var left = 0
            for (u in uris) if (runCatching { context.contentResolver.delete(u.toUri(), null, null) }.getOrDefault(0) == 0) left++
            AppLog.i("store", "Removed ${uris.size - left} files the automatic copy had put in $FOLDER.")
            index.delete()
        }
    }
}
