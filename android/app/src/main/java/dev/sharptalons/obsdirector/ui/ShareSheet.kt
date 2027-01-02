package dev.sharptalons.obsdirector.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.Busy
import dev.sharptalons.obsdirector.core.CaptionLine
import dev.sharptalons.obsdirector.core.CaptionStore
import dev.sharptalons.obsdirector.core.CaptionVideo
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.Exports
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.ShareMake
import dev.sharptalons.obsdirector.core.ShareOut
import dev.sharptalons.obsdirector.core.SharePlan
import dev.sharptalons.obsdirector.core.StudioExport
import dev.sharptalons.obsdirector.core.VideoEdit
import dev.sharptalons.obsdirector.core.VideoPart
import dev.sharptalons.obsdirector.core.VideoSizes
import dev.sharptalons.obsdirector.core.playing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Sharing one clip, from wherever it is asked (its page, a player, a row, Videos, Clip Studio): one sheet with what goes
 * (video, audio, captions, the note) and Share or Save. One sheet over everything.
 */
internal object ShareAsk {
    /**
     * [video]: a file's path or a content: address, where that place has one in mind (Clip Studio's export); null: the
     * clip's own video on this phone, if there is one.
     */
    data class Ask(val r: Recording, val c: Clip, val video: String? = null)

    private val state = MutableStateFlow<Ask?>(null)
    val asking: StateFlow<Ask?> get() = state
    fun open(r: Recording, c: Clip, video: String? = null) { state.value = Ask(r, c, video) }
    fun dismiss() { state.value = null }

    /** The note that goes with it: [text] when the switch is on and there is something in it. */
    fun note(on: Boolean, text: String): String? = text.trim().takeIf { on && it.isNotEmpty() }

    /** The note goes to the clipboard too: some apps take the file and leave the words. */
    fun copy(context: Context, note: String?) {
        if (note == null) return
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Note", note))
        // Android's own toast: it shows over the share sheet
        Toast.makeText(context, COPIED, Toast.LENGTH_LONG).show()
    }

    const val COPIED = "Note copied too. Paste it if the app leaves it out."
}

/** The video there is to share, as it was found: off the main thread. */
internal data class ShareVideo(
    val source: Uri, val path: String, val w: Int, val h: Int, val bytes: Long, val hasMs: Long,
    /** the stretches of it to keep, where the clip was cut anew since it was made; null: all of it */
    val pieces: List<Pair<Long, Long>>?,
    /** the clip's captions in the made video's times */
    val lines: List<CaptionLine>,
    /** the name its files go by */
    val name: String,
) {
    val short get() = minOf(w, h)
    val lengthMs get() = pieces?.sumOf { it.second - it.first } ?: hasMs
}

/** What was looked for: the video, or why there is none to send. */
internal class ShareFound(val video: ShareVideo?, val why: String = "")

internal fun findShareVideo(context: Context, r: Recording, c: Clip, path: String?): ShareFound {
    val phone = PhoneVideos.videos.value
    val v = if (path != null) phone.values.firstOrNull { it.path == path && it.clipId == c.id }
        else videoFile(r, c, phone.keys)?.let { phone["$it|${c.id}"] } ?: phone.values.firstOrNull { it.clipId == c.id }
    val file = path ?: v?.path ?: return ShareFound(null, "No video of it on this phone")
    val uri = StudioExport.uriOf(file)
    val saved = uri.scheme == "content"
    if (!saved && !File(uri.path ?: file).exists()) return ShareFound(null, "The video isn't on this phone any more")
    var w = 0; var h = 0; var ms = v?.lengthMs ?: 0L; var bytes = 0L
    runCatching {
        MediaMetadataRetriever().use { m ->
            if (saved) m.setDataSource(context, uri) else m.setDataSource(uri.path ?: file)
            fun n(k: Int) = m.extractMetadata(k)?.toIntOrNull() ?: 0
            w = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH); h = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            if (n(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0) w = h.also { h = w }
            if (ms <= 0) ms = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        }
        bytes = if (saved) context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L else File(uri.path ?: file).length()
    }
    if (w <= 0 || h <= 0) { w = 1280; h = 720 }
    if (ms <= 0) ms = c.keptMs
    // a file someone made (Clip Studio) goes as they made it, under its own name
    if (v == null) return ShareFound(ShareVideo(uri, file, w, h, bytes, ms, null, emptyList(), if (saved) Exports.clipFileName(r, c) else File(file).nameWithoutExtension))
    // the clip as the recording the video was cut from has it, and whether it was changed since
    val inFile = r.partIn(v.obsFile, c)
    val recut = inFile != null && runCatching { !VideoEdit.change(v, inFile, r, c).none }.getOrDefault(false) && v.keptAs != VideoEdit.sigOf(inFile)
    val all = runCatching { VideoEdit.partsOf(v) }.getOrDefault(emptyList())
    var parts: List<VideoPart> = all
    if (recut) parts = CaptionVideo.inVideo(all, v.path, inFile!!.keptParts()) ?: return ShareFound(null, "The video is an older cut. Update it on the clip's page.")
    val captions = CaptionStore.of(c.id)
    val lines = when {
        captions == null -> emptyList()
        // a video with no record of what it was cut from starts where the clip does
        parts.none { it.fileMs >= 0 } -> captions.playing(c)
        else -> CaptionVideo.onParts(captions.lines, parts) { p ->
            if (p.fileMs < 0) null else r.fromObsFile(v.obsFile, p.fileMs) ?: inFile?.let { c.startMs + p.fileMs - it.startMs }
        }
    }
    return ShareFound(ShareVideo(uri, file, w, h, bytes, ms, if (recut) parts.map { it.fromMs to it.toMs } else null, lines, Exports.clipFileName(r, c)))
}

/** What the person has chosen on the sheet. */
internal data class ShareChoice(val video: Boolean, val audio: Boolean, val captions: Boolean, val size: Int?)

/** Does what was chosen: the sound cut, the video sent as it is, or made ([ShareMake]). */
internal suspend fun shareNow(context: Context, r: Recording, c: Clip, v: ShareVideo?, choice: ShareChoice, note: String?, save: Boolean) {
    val title = clipTitle(r, c)
    if (v == null || !choice.video) {
        if (save) saveClipAudio(context, r, c) else shareClipAudio(context, r, c, note)
        return
    }
    val want = SharePlan.Want(choice.size, choice.audio, choice.captions && v.lines.isNotEmpty(), v.pieces != null)
    val size = VideoSizes.name(minOf(choice.size ?: v.short, v.short))
    if (!SharePlan.asItIs(want, v.short)) {
        val (w, h) = SharePlan.frame(v.w, v.h, choice.size)
        ShareMake.start(context, ShareMake.Spec(clipKey(r, c), c.id, r.file, title, v.name, v.source.toString(), v.path, v.pieces, w, h, size, want.audio,
            if (want.captions) v.lines else emptyList(), v.lengthMs, SharePlan.bytes(v.bytes, v.hasMs, v.lengthMs, v.short, choice.size), note, save))
        return
    }
    // as it is: copied under its name, never made again
    if (v.source.scheme == "content") {
        if (save) dev.sharptalons.obsdirector.core.Director.toast("It is saved on this phone already.")
        else ShareOut.openSaved(context, v.source, title, note = note, subject = title)
        return
    }
    val copy = withContext(Dispatchers.IO) {
        runCatching {
            val out = File(context.filesDir, "exports/$size").apply { mkdirs() }.let { File(it, "${v.name}.mp4") }
            File(v.path).copyTo(out, overwrite = true)
        }.getOrNull()
    }
    if (copy == null) return dev.sharptalons.obsdirector.core.Director.toast("Couldn't share the video. Is the phone full?")
    ShareMake.deliver(context, ShareMake.Spec(clipKey(r, c), c.id, r.file, title, v.name, v.source.toString(), v.path, null, v.w, v.h, size, true,
        emptyList(), v.lengthMs, v.bytes, note, save), copy)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShareHost() {
    val asking by ShareAsk.asking.collectAsState()
    val context = LocalContext.current
    // made before the sheet and outliving it: the file is made after it has closed
    val scope = rememberCoroutineScope()
    ShareProgressHost()
    val a = asking ?: return
    val body: @Composable () -> Unit = {
        androidx.compose.runtime.key(a) {
            val found by produceState<ShareFound?>(null) {
                value = withContext(Dispatchers.IO) { runCatching { findShareVideo(context, a.r, a.c, a.video) }.getOrElse { ShareFound(null, "Couldn't read the video") } }
            }
            // "Clip 4": its name is under the keys
            ShareWhatBody(if (a.c.title.isBlank() && a.c.number > 0) "Clip ${a.c.number}" else a.c.shortName(), a.c.note, found,
                remember { Exports.clipFileName(a.r, a.c) }, a.c.keptMs) { choice, note, save ->
                ShareAsk.dismiss()
                if (!save) ShareAsk.copy(context, note)
                val app = context.applicationContext
                Busy.launch(scope, "share:" + clipKey(a.r, a.c)) { shareNow(app, a.r, a.c, found?.video, choice, note, save) }
            }
        }
    }
    if (PickSheetInline.on) Box(Modifier.fillMaxSize().background(T.scrim), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(T.surface).padding(top = 20.dp)) { body() }
    } else ModalBottomSheet(onDismissRequest = { ShareAsk.dismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        body()
    }
}

/** The sheet's words, switches and keys; [found] null while the video is looked for. */
@Composable
internal fun ShareWhatBody(name: String, note: String, found: ShareFound?, fileName: String, soundMs: Long, onGo: (ShareChoice, String?, Boolean) -> Unit) {
    val settings by Prefs.settings.collectAsState()
    val on = settings.sendNote
    var text by remember { mutableStateOf(note) }
    var editing by remember { mutableStateOf(false) }
    var videoOn by remember { mutableStateOf(true) }
    var audioOn by remember { mutableStateOf(true) }
    var captionsOn by remember { mutableStateOf(true) }
    var size by remember { mutableStateOf<Int?>(null) }
    val v = found?.video
    val video = videoOn && v != null
    val hasCaptions = v?.lines?.isNotEmpty() == true
    val captions = video && captionsOn && hasCaptions
    fun bytes(s: Int?) = v?.let { SharePlan.bytes(it.bytes, it.hasMs, it.lengthMs, it.short, s) } ?: 0L
    fun asItIs(s: Int?) = v != null && SharePlan.asItIs(SharePlan.Want(s, audioOn, captions, v.pieces != null), v.short)
    val choice = ShareChoice(video, audioOn, captions, size)

    Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Share or save $name", style = Type.cardTitle.copy(fontSize = 20.sp), maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = 8.dp).semantics { heading() })
        SwitchRow(Icons.Outlined.Movie, "Video", when {
            found == null -> "Looking for the video…"
            v == null -> found.why
            !videoOn -> "Off: only the sound goes"
            size == null -> "Same size and quality as the original"
            else -> "Smaller, and quicker to send"
        }, video, enabled = v != null) { videoOn = it }
        if (video) Column(Modifier.fillMaxWidth().padding(start = 40.dp).selectableGroup()) {
            SharePlan.sizes(v!!.short).forEach { s ->
                SizeRow(if (s == null) "Original" else "${s}p", if (s == null) VideoSizes.name(v.short) else "",
                    (if (asItIs(s)) "" else "about ") + StudioExport.sizeLabel(bytes(s)), size == s) { size = s }
            }
        }
        SwitchRow(Icons.AutoMirrored.Outlined.VolumeUp, "Audio", if (video && !audioOn) "No sound in the video" else "With your latest edits",
            // with no video to be had there is only the sound to send
            audioOn || v == null, enabled = v != null) { audioOn = it }
        SwitchRow(Icons.Outlined.Subtitles, "Captions", when {
            !video -> "Needs the video"
            !hasCaptions -> "This clip has no captions yet"
            else -> "On the picture"
        }, captions, enabled = video && hasCaptions) { captionsOn = it }

        // the note: the switch sends it, a tap on its words changes it for this share only
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.AutoMirrored.Outlined.Notes, null, tint = T.primary)
            Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(enabled = on, role = Role.Button, onClickLabel = "Change it for this share") { editing = !editing }
                .heightIn(min = 48.dp).padding(vertical = 4.dp), verticalArrangement = Arrangement.Center) {
                Text("Send the note with it", style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
                Text(text.ifBlank { "Tap to add one" }, style = Type.body.copy(color = T.text2), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Switch(on, { x -> Prefs.update { it.copy(sendNote = x) } }, Modifier.semantics { contentDescription = "Send the note with it" },
                colors = switchColors(), thumbContent = { SwitchCheck(on) })
        }
        if (on && editing) {
            OutlinedTextField(text, { text = it.take(2000) }, modifier = Modifier.fillMaxWidth().testTag("shareNote").semantics { contentDescription = "Note to send" },
                placeholder = { Text("Add a note for this share", style = Type.body.copy(color = T.muted)) }, textStyle = Type.bodyLarge, maxLines = 5,
                shape = RoundedCornerShape(16.dp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = T.primary, unfocusedBorderColor = T.outline))
            Text("For this share only. The clip's own note stays as it is.", style = Type.meta.copy(color = T.text2))
        }

        Text("File", style = Type.meta.copy(fontWeight = FontWeight.SemiBold, color = T.text2), modifier = Modifier.padding(top = 10.dp))
        Text(buildAnnotatedString {
            append(if (video) v!!.name else fileName)
            withStyle(SpanStyle(color = T.text2)) { append(if (video) ".mp4" else ".m4a · about " + StudioExport.sizeLabel(SharePlan.audioBytes(soundMs))) }
        }, style = Type.body)

        val can = found != null && (video || audioOn || v == null)
        if (found != null && !can) Text("Switch on Video or Audio", style = Type.meta.copy(color = T.warning))
        val save: @Composable (Modifier) -> Unit = { m -> GoKey("Save", Icons.Outlined.FileDownload, can, main = false, m) { onGo(choice, ShareAsk.note(on, text), true) } }
        val share: @Composable (Modifier) -> Unit = { m -> GoKey("Share", Icons.Outlined.Share, can, main = true, m) { onGo(choice, ShareAsk.note(on, text), false) } }
        if (bigText()) Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { share(Modifier.fillMaxWidth()); save(Modifier.fillMaxWidth()) }
        else Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { save(Modifier.weight(1f)); share(Modifier.weight(1f)) }
    }
}

@Composable
private fun SwitchRow(icon: ImageVector, title: String, line: String, on: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(12.dp)).toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(icon, null, tint = if (enabled) T.primary else T.muted)
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = if (enabled) T.text else T.muted))
            Text(line, style = Type.body.copy(color = if (enabled) T.text2 else T.muted))
        }
        Switch(on, null, enabled = enabled, colors = switchColors(), thumbContent = { SwitchCheck(on) })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SizeRow(title: String, sub: String, size: String, on: Boolean, onPick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).selectable(on, role = Role.RadioButton, onClick = onPick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(20.dp).clip(CircleShape).border(if (on) 6.dp else 2.dp, if (on) T.primary else T.outline, CircleShape))
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text(title, style = Type.body.copy(fontWeight = FontWeight.SemiBold))
            if (sub.isNotEmpty()) Text(sub, style = Type.meta.copy(color = T.text2))
        }
        Text(size, style = Type.body.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"))
    }
}

@Composable
private fun GoKey(label: String, icon: ImageVector, enabled: Boolean, main: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val bg = if (!enabled) T.raised else if (main) T.primary else T.secondaryContainer
    val ink = if (!enabled) T.muted else if (main) T.onPrimary else T.onSecondaryContainer
    Row(modifier.heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp)).background(bg).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics(mergeDescendants = true) { if (!enabled) disabled() }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(20.dp))
        Text(label, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = ink), textAlign = TextAlign.Center)
    }
}
