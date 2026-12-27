package dev.sharptalons.obsdirector.ui

import android.content.Context
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.audio.ClipAudio
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipKeeper
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.RepairManager
import dev.sharptalons.obsdirector.core.SavedClips
import dev.sharptalons.obsdirector.core.SavedFiles
import dev.sharptalons.obsdirector.core.VideoJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/*
 * Clip info's quiet lines about the clip's files: how big its sound and its video are, and where each one is. Everything
 * is read from the files themselves, off the main thread; a size that can't be known is left out.
 */

/**
 * The clip's sound on this phone, as sharing it would take it: the repaired sound if that covers it, else the session's
 * saved pieces, else the clip's own copy. Empty when the phone has none; a size of null when it can't be worked out yet.
 */
private fun soundOnPhone(r: Recording, c: Clip): Pair<Boolean, Long?> {
    val kept = c.keptParts()
    val from = (c.startMs - ClipAudio.SPARE_MS).coerceAtLeast(0)
    val to = c.endMs + ClipAudio.SPARE_MS
    if (c.obsCovers(from, to)) {
        val f = File(RepairManager.dir, c.repairedFile)
        if (f.exists()) return true to stretchBytes(listOf(Piece(f.length(), c.repairedFromMs, c.repairedToMs)), kept)
    }
    val pieces = Director.sessionPieces(r, from, to).map { (file, seg) ->
        // a recording from before sessions is one file whose end isn't written down: the file says how long it is
        val end = if (seg.endMs - seg.startMs < 1L shl 40) seg.endMs else seg.startMs + (lengthOf(file) ?: 0)
        Piece(file.length(), seg.startMs, end)
    }
    if (pieces.isNotEmpty()) {
        // the live session: while the clip's end is still being written, its size isn't known
        val unsaved = Director.savedUntilMs(r.file)?.let { it < c.endMs } == true
        return true to if (unsaved) null else stretchBytes(pieces, kept)
    }
    val own = ClipKeeper.fileOf(c) ?: return (Director.savedUntilMs(r.file) != null) to null
    return true to stretchBytes(listOf(Piece(own.length(), c.ownFromMs, c.ownToMs)), kept)
}

private fun lengthOf(file: File): Long? = runCatching {
    val m = MediaMetadataRetriever()
    try { m.setDataSource(file.path); m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() } finally { m.release() }
}.getOrNull()

private fun soundFacts(context: Context, r: Recording, c: Clip, saved: SavedClips.Saved?): FileFacts? {
    saved?.let { s ->
        SavedFiles.placeOf(context, s.address, SavedFiles.CLIPS)?.let {
            return FileFacts(sizeLine("Sound", it.bytes), it.words + if (s.cut != SavedClips.cutOf(c)) " (saved before your last changes)" else "")
        }
    }
    val (here, bytes) = soundOnPhone(r, c)
    return if (here) FileFacts(sizeLine("Sound", bytes), IN_APP) else null
}

/**
 * The video: a file of it on this phone ([video]'s saved copy, as [placeOf] finds it, or its working copy), else the finished
 * one on the PC ([job]).
 */
internal fun videoFacts(video: PhoneVideo?, job: VideoJob?, placeOf: (String) -> SavedFiles.There?): FileFacts? {
    if (video != null) {
        if (video.savedUri.isNotEmpty()) placeOf(video.savedUri)?.let { return FileFacts(sizeLine("Video", it.bytes), it.words) }
        val work = File(video.path)
        if (work.isFile) return FileFacts(sizeLine("Video", work.length()), VIDEO_IN_APP)
    }
    return job?.takeIf { it.state == "done" && it.kind.isEmpty() }?.let { FileFacts(sizeLine("Video", it.video?.bytes), ON_PC) }
}

/** "Video · 380 MB" and its folder and name, then the sound's the same way: small muted text that can be held to copy. */
@Composable
internal fun ClipFileLines(r: Recording, c: Clip, video: PhoneVideo?, job: VideoJob?) {
    val context = LocalContext.current
    // only to read again when it changes: before the first read it is empty
    val saved by SavedClips.saved.collectAsState()
    val mine = saved[clipKey(r, c)]
    val facts by produceState<List<FileFacts>?>(null, r, c, video, job, mine) {
        value = withContext(Dispatchers.IO) {
            SavedClips.init(context)
            listOfNotNull(soundFacts(context, r, c, SavedClips.saved.value[clipKey(r, c)]),
                videoFacts(video, job) { SavedFiles.placeOf(context, it, SavedFiles.VIDEOS) })
        }
    }
    // until the files are read their lines hold their room unseen, so nothing moves when the words arrive
    val room = facts ?: listOfNotNull(FileFacts("Sound", IN_APP),
        if (video != null) FileFacts("Video", VIDEO_IN_APP) else if (job?.state == "done" && job.kind.isEmpty()) FileFacts("Video", ON_PC) else null)
    if (room.isEmpty()) return
    SelectionContainer(if (facts == null) Modifier.alpha(0f).clearAndSetSemantics { } else Modifier) {
        Column(Modifier.fillMaxWidth().padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            room.forEach { f ->
                Column {
                    Text(f.title, style = Type.small.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"))
                    Text(f.place, style = Type.small)
                }
            }
        }
    }
}
