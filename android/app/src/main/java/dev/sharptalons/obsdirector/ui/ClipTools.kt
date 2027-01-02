package dev.sharptalons.obsdirector.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import dev.sharptalons.obsdirector.audio.ClipAudio
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Exporter
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.SavedClips
import dev.sharptalons.obsdirector.core.SavedFiles
import dev.sharptalons.obsdirector.core.Tag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

/** Plays part of a clip from the saved session audio; works during the session too. */
internal fun playClip(r: Recording, c: Clip, key: String, from: Long = c.startMs, to: Long = c.endMs, at: Long = from) =
    Director.playClip(r, c, key, from, to, at)

/** Plays an OBS recording's sound from its start (see [playAacAt]). */
internal fun playAac(file: String) = playAacAt(file, 0)

internal fun shareAac(context: Context, file: String) {
    val f = Director.aacFile(file)
    if (!f.exists()) return
    dev.sharptalons.obsdirector.core.ShareOut.open(context, f, "audio/mp4", "Share the AAC file")
}

/**
 * Cuts the clip as it is now (edits included) and opens the share sheet with it, where **Save to
 * phone** puts it in OBS Director › Clips. Takes a moment: callers run it through [dev.sharptalons.obsdirector.core.Busy].
 */
internal suspend fun shareClipAudio(context: Context, r: Recording, c: Clip, note: String? = null) {
    val out = cutClipAudio(context, r, c) ?: return
    dev.sharptalons.obsdirector.core.ShareOut.open(context, out, "audio/mp4", "Share or save this clip", subject = clipTitle(r, c), clip = clipKey(r, c), cut = SavedClips.cutOf(c), note = note)
}

/** Shares a session's whole sound, [lengthMs] long, as it is now. */
internal suspend fun shareSessionSound(context: Context, r: Recording, lengthMs: Long) {
    val out = cutClipAudio(context, r, Clip("session", r.shownFromMs, r.shownFromMs + lengthMs, note = "Whole session", createdAt = r.startedAt)) ?: return
    dev.sharptalons.obsdirector.core.ShareOut.open(context, out, "audio/mp4", "Share sound")
}

/** Cuts each of [clips] as it is now and opens the share sheet with them all (Recordings › Select › Share). */
internal suspend fun shareClipsAudio(context: Context, clips: List<Pair<Recording, Clip>>) {
    val made = clips.mapNotNull { (r, c) -> cutClipAudio(context, r, c, quiet = clips.size > 1)?.let { it to (r to c) } }
    val files = made.map { it.first }
    // the ones without sound on this phone are said, once, for them all
    shareWords(files.size, clips.size)?.let { if (clips.size > 1) Director.toast(it) }
    if (files.isEmpty()) return
    if (files.size == 1) {
        val (r, c) = made[0].second
        dev.sharptalons.obsdirector.core.ShareOut.open(context, files[0], "audio/mp4", "Share or save this clip", clip = clipKey(r, c), cut = SavedClips.cutOf(c))
        return
    }
    val uris = ArrayList(files.mapNotNull { f -> runCatching { FileProvider.getUriForFile(context, "${context.packageName}.share", f) }.getOrNull() })
    dev.sharptalons.obsdirector.MainIntents.openElsewhere(context, Intent.createChooser(Intent(Intent.ACTION_SEND_MULTIPLE).setType("audio/mp4")
        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share ${files.size} clips")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Cuts the clip as it is now and puts it in OBS Director › Clips on this phone (Save to phone on the clip sheet). */
internal suspend fun saveClipAudio(context: Context, r: Recording, c: Clip) {
    val out = cutClipAudio(context, r, c) ?: return
    val saved = withContext(Dispatchers.IO) {
        // saved and written down in one hold, so a move can't come between
        synchronized(SavedFiles.lock) {
            SavedFiles.save(context, out, SavedFiles.CLIPS, out.name, "audio/mp4")?.also { SavedClips.remember(context, clipKey(r, c), it.toString(), SavedClips.cutOf(c)) }
        }?.let { SavedFiles.wordsFor(context, it.toString(), SavedFiles.CLIPS) }
    }
    Director.toast(if (saved != null) "Saved to $saved." else "Couldn't save the clip to the phone.")
}

/** The clip's sound as it is now (edits included), cut into a file to share or save; null (with a message) when it can't be. */
private suspend fun cutClipAudio(context: Context, r: Recording, c: Clip, quiet: Boolean = false): File? {
    val pieces = Director.clipAudio(r, c, (c.startMs - ClipAudio.SPARE_MS).coerceAtLeast(0), c.endMs + ClipAudio.SPARE_MS)
    if (pieces.isEmpty()) { if (!quiet) Director.toast("This clip's audio isn't saved on this device."); return null }
    val dir = File(context.filesDir, "exports").apply { mkdirs() }
    val out = File(dir, dev.sharptalons.obsdirector.core.Exports.clipFileName(r, c) + ".m4a")
    val ok = withContext(Dispatchers.IO) { ClipAudio.cut(pieces, c.startMs, c.endMs, out, c.cleanSkips().map { it.fromMs to it.toMs }) }
    if (!ok) { if (!quiet) Director.toast("Couldn't cut the clip's audio."); return null }
    return out
}
