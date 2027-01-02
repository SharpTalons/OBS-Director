package dev.sharptalons.obsdirector.ui

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.AddedVideo
import dev.sharptalons.obsdirector.core.AppLog
import dev.sharptalons.obsdirector.core.CaptionStore
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Cuts
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Layers
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.StudioEditor
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.StudioProjects
import dev.sharptalons.obsdirector.core.VideoEdit
import dev.sharptalons.obsdirector.core.VideoPart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/** A video ready to go into a project: what is kept of it, and its parts (their source not said yet). */
internal data class NewVideo(val added: AddedVideo, val parts: List<VideoPart>) {
    val lengthMs: Long get() = Cuts.total(parts)
}

/**
 * The videos of clips on this phone, newest first: each is used where it is, as its plain file (never the one Clip Studio
 * saved over it). One whose file is gone is left out. Reads the phone: not on the main thread.
 */
internal fun phoneClips(recordings: List<Recording>, videos: Collection<PhoneVideo>): List<NewVideo> =
    videos.sortedByDescending { it.savedAt }.mapNotNull { v ->
        val r = recordings.firstOrNull { rec -> rec.clips.any { it.id == v.clipId } } ?: return@mapNotNull null
        val c = r.clips.first { it.id == v.clipId }
        val parts = VideoEdit.partsOf(v.copy(parts = emptyList()))
        if (parts.isEmpty() || VideoEdit.missing(parts).isNotEmpty()) return@mapNotNull null
        NewVideo(AddedVideo(path = parts.first { !it.still }.path, name = c.label.ifBlank { clipTitle(r, c) }, clip = "${r.file}|${c.id}",
            lengthMs = Cuts.total(parts), obsFile = v.obsFile), parts)
    }

/**
 * Puts [videos] into the project as one step: after the video [anchor] is of, or at the end. A clip that brings captions
 * into a project whose own clip has none turns them on.
 */
internal fun withVideos(p: StudioProject, videos: List<NewVideo>, anchor: VideoPart?, newId: () -> String = ClipStore::newId): StudioProject {
    val added = videos.map { it.added.copy(id = newId()) }
    val parts = videos.zip(added).flatMap { (v, a) -> v.parts.map { it.copy(src = a.id) } }
    val at = anchor?.let { p.parts.indexOf(it) } ?: -1
    val next = if (at >= 0) Layers.insertAfter(p, at, parts, added) else Layers.append(p, parts, added)
    fun captioned(clip: String) = CaptionStore.of(clip.substringAfter('|'))?.lines?.isNotEmpty() == true
    return if (!p.captions.on && !captioned(p.clip) && added.any { captioned(it.clip) }) next.copy(captions = next.captions.copy(on = true)) else next
}

/** Gallery videos on their way into the app, by project: it goes on when the studio is left, and can be cancelled. */
internal object GalleryCopy {
    class Coming(val which: Int, val of: Int, val done: Float)
    val coming = mutableStateMapOf<String, Coming>()
    private val jobs = HashMap<String, Job>()

    fun cancel(key: String) { jobs.remove(key)?.cancel(); coming.remove(key) }


    fun start(context: Context, ed: StudioEditor, uris: List<Uri>, anchor: VideoPart?, then: () -> Unit = {}) {
        val app = context.applicationContext
        val key = ed.project.key
        if (key in coming) { Director.toast("Wait for the videos being copied first."); return }
        coming[key] = Coming(1, uris.size, 0f)
        val job = StudioImports.bring(ed, {
            val kept = ArrayList<NewVideo>()
            var all = false
            try {
                uris.forEachIndexed { i, uri ->
                    keepVideo(app, uri) { done -> coming[key] = Coming(i + 1, uris.size, done) }?.let { kept += it }
                }
                all = true
            } finally {
                // cancelled: nothing of it stays
                if (!all) kept.forEach { File(it.added.path).delete() }
                // (not those of a copy started since)
                if (jobs[key] === coroutineContext[Job] || key !in jobs) { coming.remove(key); jobs.remove(key) }
            }
            if (kept.size < uris.size) Director.toast(if (kept.isEmpty()) "Couldn't copy that video. Check there is free space." else "${uris.size - kept.size} videos couldn't be copied.")
            kept.ifEmpty { null }
        }, { got -> withVideos(this, got, anchor) }) { then() }
        jobs[key] = job
    }

    /** Copies a video from the gallery into the app's own storage, saying how far it is (0..1); null when it can't be read. */
    private suspend fun keepVideo(context: Context, uri: Uri, progress: (Float) -> Unit): NewVideo? {
        val media = StudioProjects.mediaFolder() ?: return null
        val id = ClipStore.newId()
        val out = File(media, "video-$id.mp4")
        var whole = false
        try {
            val (name, size) = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0).orEmpty() to c.getLong(1) else null
                    }
                }.getOrNull() ?: ("" to 0L)
            }
            var said = 0f
            val copied = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)!!.use { input ->
                        out.outputStream().use { output ->
                            val buffer = ByteArray(1 shl 18)
                            var had = 0L
                            while (true) {
                                coroutineContext.ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                output.write(buffer, 0, n)
                                had += n
                                val done = if (size > 0) (had.toFloat() / size).coerceIn(0f, 1f) else 0f
                                if (done - said >= 0.02f) { said = done; withContext(Dispatchers.Main) { progress(done) } }
                            }
                        }
                    }
                }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; AppLog.w("studio", "Couldn't copy a video: ${it.message}") }.isSuccess
            }
            val length = if (!copied) 0L else withContext(Dispatchers.IO) {
                runCatching {
                    val m = MediaMetadataRetriever()
                    try {
                        m.setDataSource(out.path)
                        m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    } finally { m.release() }
                }.getOrDefault(0L)
            }
            if (length <= 0) return null
            whole = true
            return NewVideo(AddedVideo(path = out.path, name = name.substringBeforeLast('.').ifBlank { "Video" }, lengthMs = length), listOf(VideoPart(out.path, 0, length)))
        } finally { if (!whole) out.delete() }
    }
}

/** "Copying video 1 of 2 · 45%" with Cancel, while gallery videos come into the project [key]. */
@Composable
internal fun CopyingNote(key: String) {
    val now = GalleryCopy.coming[key] ?: return
    val percent = (now.done * 100).toInt()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Copying video ${now.which} of ${now.of} · $percent%", style = Type.body.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
            Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button) { GalleryCopy.cancel(key) }.padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center) { Text("Cancel", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.Medium)) }
        }
        LinearProgressIndicator({ now.done }, Modifier.fillMaxWidth().height(4.dp), color = T.primary, trackColor = T.raised)
    }
}

/** Two choices side by side, as tall as their words need. */
@Composable
private fun Choice(options: List<Pair<String, String>>, current: String, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(T.sunken).padding(3.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Max)) {
        options.forEach { (id, label) ->
            val on = id == current
            Box(Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).clip(RoundedCornerShape(18.dp)).background(if (on) T.secondaryContainer else Color.Transparent)
                .clickable(role = Role.RadioButton) { onPick(id) }.semantics { selected = on }.padding(horizontal = 8.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                Text(label, style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (on) T.onSecondaryContainer else T.text2), textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * Add video: clips on this phone (several at once, in the order tapped) or videos from the gallery, after this video or at
 * the end.
 */
@Composable
internal fun AddVideoSheet(ed: StudioEditor, ui: StudioUi, startTab: String = "phone") {
    val context = LocalContext.current
    var tab by remember { mutableStateOf(startTab) }
    var put by remember { mutableStateOf("end") }
    var chosen by remember { mutableStateOf(emptyList<NewVideo>()) }
    val recordings by ClipStore.recordings.collectAsState()
    val videos by PhoneVideos.videos.collectAsState()
    val clips by produceState<List<NewVideo>?>(null, recordings, videos) { value = withContext(Dispatchers.IO) { phoneClips(recordings, videos.values) } }
    fun close() { ui.addingVideo = false }
    /** the part whose video they go after: the chosen one, else the one at the line */
    fun anchor(): VideoPart? {
        if (put == "end") return null
        val parts = ed.project.parts
        return parts.getOrNull((ui.chosen as? Pick.Part)?.index ?: Cuts.at(parts, ui.t).first)
    }
    fun added() {
        ui.tab = StudioCat.PICTURE
        ui.choose(null)
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        GalleryCopy.start(context, ed, uris, anchor()) { added() }
        close()
    }
    MockSheet(::close, scroll = false) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SheetTitle("Add video", if (ed.project.kind == StudioProject.SOUND) "The project becomes a video: its sound plays under black, with your photos over it." else null)
            Choice(listOf("phone" to "Clips on this phone", "gallery" to "Gallery"), tab) { tab = it }
            val list = clips
            if (tab == "gallery") {
                Text("The videos are copied into the app, so they stay even if the gallery's are deleted.", style = Type.body.copy(color = T.text2))
                MainButton("Choose videos", Icons.Outlined.VideoLibrary, height = 56.dp) {
                    pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                }
            } else if (list == null) Text("Looking…", style = Type.body.copy(color = T.text2))
            else if (list.isEmpty()) Text("No clip's video is on this phone yet. Bring one from a clip's page.", style = Type.body.copy(color = T.text2))
            else list.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { v ->
                        val n = chosen.indexOfFirst { it.added.clip == v.added.clip }
                        val say = "${v.added.name}, ${clipLength(v.lengthMs)}" + if (n >= 0) ", number ${n + 1}" else ""
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Checkbox) { chosen = if (n >= 0) chosen.filterIndexed { i, _ -> i != n } else chosen + v }
                            .semantics(mergeDescendants = true) { selected = n >= 0; contentDescription = say }) {
                            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(T.raised)
                                .then(if (n >= 0) Modifier.border(3.dp, T.primary, RoundedCornerShape(12.dp)) else Modifier)) {
                                rememberFrame(v.added.path, 0)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                                if (n >= 0) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(28.dp).clip(CircleShape).background(T.primary).clearAndSetSemantics { },
                                    contentAlignment = Alignment.Center) { Text("${n + 1}", style = Type.body.copy(color = T.onPrimary, fontWeight = FontWeight.Bold)) }
                                Text(clipLength(v.lengthMs), style = Type.small.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.7f))
                                        .padding(horizontal = 6.dp).clearAndSetSemantics { })
                            }
                            Text(v.added.name, style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium), maxLines = 2,
                                modifier = Modifier.padding(start = 2.dp, top = 4.dp).clearAndSetSemantics { })
                        }
                    }
                    if (row.size == 1) Box(Modifier.weight(1f))
                }
            }
        }
        Lab("Put them")
        Choice(listOf("end" to "At the end", "after" to "After this one"), put) { put = it }
        if (tab == "phone") {
            val longer = chosen.sumOf { it.lengthMs }
            MainButton(when (chosen.size) { 0 -> "Choose a video"; 1 -> "Add 1 video · ${clipLength(longer)} longer"; else -> "Add ${chosen.size} videos · ${clipLength(longer)} longer" },
                Icons.Outlined.Add, height = 56.dp, enabled = chosen.isNotEmpty()) {
                val where = anchor()
                ed.edit { withVideos(this, chosen, where) }
                added(); close()
            }
        }
    }
}
