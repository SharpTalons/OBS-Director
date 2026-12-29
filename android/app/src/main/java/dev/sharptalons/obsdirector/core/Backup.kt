package dev.sharptalons.obsdirector.core

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Every clip with its note, tags, star and own copy of its sound, in one .zip the person keeps.
 * Restoring it on this or another phone adds the clips that aren't there yet; nothing is replaced.
 * Session audio isn't in it (it's large and cleared after a while): each clip carries its own sound.
 */
object Backup {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private const val LIST = "backup.json"
    private const val AUDIO = "clipaudio/"
    /** the clips' captions; older versions pass over it */
    private const val CAPTIONS = "captions.json"

    /** Writes the backup to [uri]; returns how many clips went in, or -1 if it couldn't be written. */
    suspend fun write(context: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
        val recs = ClipStore.recordings.value.filter { it.clips.isNotEmpty() }.map { r ->
            r.copy(live = false, audioFile = null, envelope = emptyList(), segments = emptyList(), gaps = emptyList(), sessionGaps = emptyList(),
                // the OBS repair is made again from the OBS copy; the phone's own sound travels with the clip
                clips = r.clips.map { it.copy(repairedFile = "", audioSource = "live", sourceChosen = false) })
        }
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { raw ->
                ZipOutputStream(raw).use { zip ->
                    zip.putNextEntry(ZipEntry(LIST))
                    zip.write(json.encodeToString(recs).toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                    val captions = CaptionStore.forBackup(recs)
                    if (captions.isNotEmpty()) {
                        zip.putNextEntry(ZipEntry(CAPTIONS))
                        zip.write(json.encodeToString(captions).toByteArray(Charsets.UTF_8))
                        zip.closeEntry()
                    }
                    for (r in recs) for (c in r.clips) {
                        val f = ClipKeeper.fileOf(c) ?: continue
                        zip.putNextEntry(ZipEntry(AUDIO + f.name))
                        f.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            } ?: error("couldn't open the file")
            recs.sumOf { it.clips.size }
        }.getOrElse { AppLog.e("backup", "Couldn't write the backup.", it); -1 }
    }

    /** Reads a backup from [uri]; returns how many clips were added, or -1 if it couldn't be read. */
    suspend fun restore(context: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
        runCatching {
            var recs: List<Recording>? = null
            var captions = emptyList<Captions>()
            context.contentResolver.openInputStream(uri)?.use { raw ->
                ZipInputStream(raw).use { zip ->
                    var e = zip.nextEntry
                    while (e != null) {
                        when {
                            e.isDirectory -> {}
                            e.name == LIST -> recs = json.decodeFromString<List<Recording>>(String(zip.readAtMost(RestoreFile.MOST_PART), Charsets.UTF_8))
                            e.name == CAPTIONS -> captions = runCatching {
                                json.decodeFromString<List<Captions>>(String(zip.readAtMost(RestoreFile.MOST_PART), Charsets.UTF_8)) }.getOrDefault(emptyList())
                            e.name.startsWith(AUDIO) -> ClipKeeper.importFile(File(e.name).name, zip.readAtMost(RestoreFile.MOST_PART).inputStream())
                        }
                        e = zip.nextEntry
                    }
                }
            } ?: error("couldn't open the file")
            val list = recs ?: error("this isn't an OBS Director backup")
            val added = ClipStore.importClips(list)
            CaptionStore.takeIn(captions, ClipStore.recordings.value)
            added
        }.getOrElse { AppLog.e("backup", "Couldn't restore the backup.", it); -1 }
    }
}
