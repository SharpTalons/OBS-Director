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

    /**
     * The name of every file made of a clip, "2027-01-03 10-00-00 – Clip 2 – Choir intro": the OBS recording that holds it
     * (or, where OBS didn't record, when the session began), its number and its name or note.
     */
    fun clipFileName(r: Recording, c: Clip): String = safeName(clipParts(r, c))

    /** A Clip Studio project's file: "Project 1 – " and the clip's. */
    fun projectFileName(project: String, r: Recording, c: Clip): String = safeName(listOf(project) + clipParts(r, c))

    private fun clipParts(r: Recording, c: Clip): List<String> = listOf(
        r.homeFile(c)?.substringBeforeLast('.') ?: java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss", java.util.Locale.US).format(java.util.Date(r.startedAt)),
        // a clip from before numbers is told apart by where it starts
        if (c.number > 0) "Clip ${c.number}" else "Clip at ${Director.tc(c.startMs).replace(':', '-')}",
        c.label.trim())

    /**
     * [parts] joined with " – ", safe for any phone or PC: no character a file can't have, at most 120 letters and 200 bytes
     * (a file system counts bytes, and leaves room for the ending), and no dot or space at the end.
     */
    internal fun safeName(parts: List<String>): String {
        val all = parts.filter { it.isNotBlank() }.joinToString(" – ").replace(Regex("[\\\\/:*?\"<>|\\p{Cc}]"), "_").trim()
        val out = StringBuilder()
        var at = 0; var bytes = 0; var letters = 0
        while (at < all.length && letters < 120) {
            val p = all.codePointAt(at)
            val size = if (p < 0x80) 1 else if (p < 0x800) 2 else if (p < 0x10000) 3 else 4
            if (bytes + size > 200) break
            out.appendCodePoint(p); bytes += size; letters++; at += Character.charCount(p)
        }
        return out.toString().trimEnd(' ', '.', '–').ifEmpty { "Clip" }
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
