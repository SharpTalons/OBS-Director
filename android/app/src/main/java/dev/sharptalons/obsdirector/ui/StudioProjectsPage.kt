package dev.sharptalons.obsdirector.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Cuts
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.StudioProjects
import dev.sharptalons.obsdirector.core.VideoEdit
import dev.sharptalons.obsdirector.core.named
import dev.sharptalons.obsdirector.core.nextProjectName
import dev.sharptalons.obsdirector.core.projectsOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Clip Studio's first page: the clip's projects, the one worked on last first, and New project.
 */

/** The longest a project's name can be. */
internal const val NAME_MAX = 60

/** "Today, 14:05", "Yesterday, 14:05" or "21 December 2026": when a project was last changed. */
internal fun changedWords(at: Long, now: Long = System.currentTimeMillis(), locale: Locale = Locale.getDefault()): String =
    nearDay(at, now)?.let { "$it, ${SimpleDateFormat("HH:mm", locale).format(Date(at))}" } ?: DateFormat.getDateInstance(DateFormat.LONG, locale).format(Date(at))

/** "42 seconds", "1 minute 5 seconds", "1 hour 2 minutes": a length to be said. */
internal fun lengthSays(ms: Long): String {
    val s = (ms.coerceAtLeast(0) + 500) / 1000
    fun n(k: Long, word: String) = if (k == 1L) "1 $word" else "$k ${word}s"
    return when {
        s >= 3600 -> listOfNotNull(n(s / 3600, "hour"), n(s / 60 % 60, "minute").takeIf { s / 60 % 60 > 0 }).joinToString(" ")
        s >= 60 -> listOfNotNull(n(s / 60, "minute"), n(s % 60, "second").takeIf { s % 60 > 0 }).joinToString(" ")
        else -> n(s, "second")
    }
}

/** A project's whole row said at once: "Project 1, video, 42 seconds, changed today at 14:05, not exported yet". */
internal fun projectSays(p: StudioProject, now: Long = System.currentTimeMillis(), locale: Locale = Locale.getDefault()): String {
    val at = maxOf(p.updatedAt, p.createdAt)
    val changed = if (at <= 0) null else "changed " + (nearDay(at, now)?.let { "${it.lowercase(locale)} at ${SimpleDateFormat("HH:mm", locale).format(Date(at))}" }
        ?: changedWords(at, now, locale))
    return listOfNotNull(p.name, if (p.kind == StudioProject.VIDEO) "video" else "sound", lengthSays(Cuts.total(p.parts)), p.sourceName.ifBlank { null },
        changed, "not exported yet".takeIf { p.dirty }).joinToString(", ")
}

/** The clip's video on this phone, if it has one. */
internal fun clipVideo(r: Recording, c: Clip, videos: Map<String, PhoneVideo>): PhoneVideo? = videoFile(r, c, videos.keys)?.let { videos["$it|${c.id}"] }

/** The video a video project of [key] works on: its own OBS file's; if the recording has no such file any more, the clip's. */
internal fun videoOf(r: Recording, c: Clip, key: String, videos: Map<String, PhoneVideo>): PhoneVideo? {
    val file = key.substringBefore('|')
    return videos["$file|${c.id}"] ?: if (file in r.obsFiles()) null else clipVideo(r, c, videos)
}

/**
 * A new project on [c]: on its [video], or with none on its sound ([source] a booth-list clip's). It isn't kept until something
 * in it changes. Reads the kept projects, for the number in its name.
 */
internal fun newProject(r: Recording, c: Clip, video: PhoneVideo?, source: String = "", sourceName: String = ""): StudioProject {
    val clip = "${r.file}|${c.id}"
    val names = named(projectsOf(StudioProjects.all(), r.file, c.id)).map { it.name }
    return StudioProject("${video?.key ?: clip}|${ClipStore.newId()}", if (video != null) StudioProject.VIDEO else StudioProject.SOUND,
        name = nextProjectName(names), createdAt = System.currentTimeMillis(), clip = clip, source = source, sourceName = sourceName)
}

/** Whether a video carries work from before there were projects: words, photos or cuts on it. */
internal fun hasOwnWork(v: PhoneVideo) = v.words.isNotEmpty() || v.photos.isNotEmpty() || v.parts.isNotEmpty()

/**
 * The clip's projects as the list shows them, each with a name (given once and kept). Work on a video from before there were
 * projects becomes one. Reads the phone: not on the main thread.
 */
internal fun listedProjects(r: Recording, c: Clip, videos: Collection<PhoneVideo>): List<StudioProject> {
    // (none of its video's: what a project replaced the phone's video with is that project's already)
    val none = projectsOf(StudioProjects.all(), r.file, c.id).none { it.kind == StudioProject.VIDEO && !it.soundBased }
    videos.filter { none && it.clipId == c.id && hasOwnWork(it) && !StudioProjects.exists(it.key) }.forEach { v ->
        StudioProjects.save(workOf(r, c, v))
    }
    val found = projectsOf(StudioProjects.all(), r.file, c.id)
    return named(found).also { keepNames(found, it) }
}

/** What is on video [v], as a project of its own. */
private fun workOf(r: Recording, c: Clip, v: PhoneVideo) = StudioProject(v.key, StudioProject.VIDEO, v.fromMs, v.toMs, v.skips, VideoEdit.partsOf(v), v.words,
    photos = v.photos, layers = defaultLayers(), updatedAt = v.savedAt.coerceAtLeast(1), clip = "${r.file}|${c.id}")

/** Before video [v] is replaced: what was put on it is in a Clip Studio project, also where one was deleted. Off the main thread. */
internal fun keepWork(r: Recording, c: Clip, v: PhoneVideo) {
    if (hasOwnWork(v) && listedProjects(r, c, listOf(v)).none { it.kind == StudioProject.VIDEO && !it.soundBased }) StudioProjects.save(workOf(r, c, v))
}

/** Keeps the names just given: the name only, of each project as it is now. */
internal fun keepNames(found: List<StudioProject>, named: List<StudioProject>) =
    named.forEachIndexed { i, p -> if (p.name != found[i].name) StudioProjects.change(p.key) { if (name.isBlank()) copy(name = p.name) else this } }

internal fun renameProject(p: StudioProject, name: String) { StudioProjects.change(p.key) { copy(name = name) } }

/**
 * Takes [p] off for good. Where its video has work on it, an empty project is left under the video's own key (not listed), so
 * that work doesn't come back into the list as a project of its own.
 */
internal fun dropProject(p: StudioProject, clipId: String, videos: Map<String, PhoneVideo>) {
    val v = if (p.kind == StudioProject.VIDEO && !p.soundBased) videos["${p.key.substringBefore('|')}|$clipId"] else null
    val blank = v != null && hasOwnWork(v) && (p.key == v.key || !StudioProjects.exists(v.key))
    StudioImports.forget(p.key)
    if (!blank || p.key != v!!.key) StudioProjects.delete(p.key)
    if (blank) StudioProjects.save(StudioProject(v!!.key, StudioProject.VIDEO))
}

@Composable
internal fun StudioProjectsPage(r: Recording, c: Clip, onClose: () -> Unit) {
    val videos by PhoneVideos.videos.collectAsState()
    val changes by StudioProjects.changes.collectAsState()
    val all by produceState<List<StudioProject>?>(null, changes, videos, c.id) {
        value = withContext(Dispatchers.IO) { listedProjects(r, c, videos.values) }
    }
    val video = clipVideo(r, c, videos)
    val sound by produceState<Boolean?>(null, r, c) { value = withContext(Dispatchers.IO) { Director.savedClipAudio(r, c, c.startMs, c.endMs).isNotEmpty() } }
    val name = c.label.ifBlank { clipTitle(r, c) }
    // deleted, with Undo for a moment: off the list at once, gone for good after that (or on leaving)
    var hidden by remember { mutableStateOf(setOf<String>()) }
    var undo by remember { mutableStateOf<StudioProject?>(null) }
    fun finish() { undo?.let { dropProject(it, c.id, PhoneVideos.videos.value) }; undo = null }
    LaunchedEffect(undo) { if (undo != null) { delay(6000); finish() } }
    DisposableEffect(Unit) { onDispose { finish() } }
    var renaming by remember { mutableStateOf<StudioProject?>(null) }
    var asking by remember { mutableStateOf(false) }
    val shown = all?.filter { it.key !in hidden }

    fun open(p: StudioProject) {
        if (p.kind == StudioProject.VIDEO && !p.soundBased && videoOf(r, c, p.key, videos) == null) Director.toast("The video isn't on this phone.")
        else ClipStudioing.edit(p)
    }
    fun start(onVideo: Boolean) { asking = false; ClipStudioing.edit(newProject(r, c, video.takeIf { onVideo })) }

    val body: @Composable () -> Unit = {
        BackHandler { onClose() }
        Box(Modifier.fillMaxSize().background(T.ground)) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                EditorTop(small = "Clip Studio", title = name, onClose = onClose, action = "", actionEnabled = false, onAction = {})
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (shown != null && shown.isEmpty()) Column(Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("No projects yet", style = Type.lead.copy(fontSize = 20.sp, fontWeight = FontWeight.Medium),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.semantics { heading() })
                        Text("Start one with this clip. It saves by itself as you work.", style = Type.body.copy(color = T.text2),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    } else if (shown != null) Projects(r, c, video, shown, ::open, { renaming = it }) { p -> finish(); hidden = hidden + p.key; undo = p }
                }
                undo?.let { p ->
                    Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(T.inverseSurface)
                        .semantics { liveRegion = LiveRegionMode.Polite }.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Project deleted", style = Type.body.copy(color = T.inverseOnSurface, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
                        Text("Undo", style = Type.body.copy(color = T.inversePrimary, fontWeight = FontWeight.Bold),
                            modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                                .clickable(role = Role.Button) { hidden = hidden - p.key; undo = null }.padding(horizontal = 14.dp, vertical = 14.dp))
                    }
                }
                Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    BoxMainKey(BoxKey("New project", Icons.Outlined.Add, enabled = sound != null) {
                        if (video != null && sound == true) asking = true else start(onVideo = video != null)
                    })
                }
            }
            Messages(Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 56.dp))
        }
    }
    if (ClipStudioing.inPlace) body()
    else Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)) { body() }

    if (asking) MenuSheet("New project", name, onDismiss = { asking = false }) {
        RowGroup {
            ActionRow("With the video", Icons.Outlined.Movie, chevron = false, onClick = { start(onVideo = true) })
            ActionRow("With the sound", Icons.Outlined.GraphicEq, sub = "Photos, words and music over the sound", chevron = false, line = false, onClick = { start(onVideo = false) })
        }
    }
    renaming?.let { p -> RenameProject(p.name, onSave = { renameProject(p, it); renaming = null }, onDismiss = { renaming = null }) }
}

@Composable
private fun Projects(r: Recording, c: Clip, video: PhoneVideo?, shown: List<StudioProject>, onOpen: (StudioProject) -> Unit,
                     onRename: (StudioProject) -> Unit, onDelete: (StudioProject) -> Unit) {
    val state = rememberLazyListState()
    // back from a project: its row is in sight and has the focus again
    val back = remember { FocusRequester() }
    val last = remember { ClipStudioing.last }
    LaunchedEffect(Unit) {
        val at = shown.indexOfFirst { it.key == last }
        if (at >= 0) { state.scrollToItem(at); runCatching { back.requestFocus() } }
    }
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item("head") {
            Text("Projects", style = Type.lead.copy(fontSize = 20.sp, fontWeight = FontWeight.Medium), modifier = Modifier.padding(start = 4.dp, bottom = 10.dp).semantics { heading() })
        }
        itemsIndexed(shown, key = { _, p -> p.key }) { i, p ->
            val big = if (i == 0) 24.dp else 4.dp
            val small = if (i == shown.lastIndex) 24.dp else 4.dp
            ProjectRow(r, c, video, p, Modifier.fillMaxWidth().clip(RoundedCornerShape(big, big, small, small)).background(T.surface),
                if (p.key == last) Modifier.focusRequester(back) else Modifier, { onOpen(p) }, { onRename(p) }, { onDelete(p) })
        }
    }
}

@Composable
private fun ProjectRow(r: Recording, c: Clip, video: PhoneVideo?, p: StudioProject, modifier: Modifier, focus: Modifier,
                       onOpen: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    val says = remember(p) { projectSays(p) }
    val at = maxOf(p.updatedAt, p.createdAt)
    val words: @Composable (Modifier) -> Unit = { m ->
        Column(m, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(p.name, style = Type.bodyLarge.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium), maxLines = if (bigText()) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull((if (p.kind == StudioProject.VIDEO) "Video" else "Sound") + " · " + editorLength(Cuts.total(p.parts)), p.sourceName.ifBlank { null }).joinToString(" · "),
                style = Type.body.copy(color = T.muted, fontFeatureSettings = "tnum"))
            if (at > 0) Text(changedWords(at), style = Type.body.copy(color = T.muted, fontFeatureSettings = "tnum"))
            if (p.dirty) Text("Not exported yet", style = Type.body.copy(color = T.warning, fontWeight = FontWeight.Medium))
        }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        val open = Modifier.weight(1f).then(focus).clickable(role = Role.Button, onClickLabel = "Open", onClick = onOpen)
            .semantics(mergeDescendants = true) { contentDescription = says }.heightIn(min = 72.dp).padding(start = 12.dp, top = 10.dp, bottom = 10.dp)
        // large text: the picture over the words, so they get the row's width
        if (bigText()) Column(open, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ProjectPicture(r, c, video, p); words(Modifier.clearAndSetSemantics { })
        } else Row(open, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ProjectPicture(r, c, video, p); words(Modifier.weight(1f).clearAndSetSemantics { })
        }
        var menu by remember { mutableStateOf(false) }
        Box(Modifier.padding(end = 4.dp)) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { menu = true }.semantics { contentDescription = "More for ${p.name}" },
                contentAlignment = Alignment.Center) { Icon(Icons.Outlined.MoreVert, null, tint = T.text2) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = T.surfaceHigh) {
                CompositionLocalProvider(LocalEditorMenuClose provides { menu = false }) {
                    EditorMenuItem("Rename", Icons.Outlined.Edit, onRename)
                    EditorMenuItem("Delete project", Icons.Outlined.Delete, onDelete)
                }
            }
        }
    }
}

/** 96 wide, 16:9: the project's thumbnail or first photo, else the clip's video picture, else the sound's bars on the blue ground. */
@Composable
private fun ProjectPicture(r: Recording, c: Clip, video: PhoneVideo?, p: StudioProject) {
    val path = listOf(p.cover, p.shots.firstOrNull()?.path.orEmpty(), p.photos.firstOrNull()?.path.orEmpty()).firstOrNull { it.isNotBlank() }?.removePrefix("file://")
    val photo by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, path) { value = path?.let { withContext(Dispatchers.IO) { decodePath(it, 320)?.asImageBitmap() } } }
    val picture = photo ?: video?.let { rememberFrame(it.path, it.savedAt) }
    Box(Modifier.width(96.dp).size(96.dp, 54.dp).clip(RoundedCornerShape(12.dp)).background(if (picture != null) T.raised else SoundGround).clearAndSetSemantics { },
        contentAlignment = Alignment.Center) {
        if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else SoundBars(rememberClipPeaks(r, c), Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 12.dp))
    }
}

/** Rename a project: the present name selected; Save is off while it is empty. */
@Composable
internal fun RenameProject(now: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(now, TextRange(0, now.length))) }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = T.surface,
        title = { Text("Rename project", style = Type.cardTitle) },
        text = {
            OutlinedTextField(value, { value = if (it.text.length <= NAME_MAX) it else it.copy(text = it.text.take(NAME_MAX)) }, singleLine = true,
                shape = RoundedCornerShape(16.dp), textStyle = Type.body.copy(fontSize = 16.sp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = T.primary, unfocusedBorderColor = T.control, focusedTextColor = T.text,
                    unfocusedTextColor = T.text, cursorColor = T.primary),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Project name" })
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        },
        confirmButton = { TextButton(onClick = { onSave(value.text.trim()) }, enabled = value.text.isNotBlank()) { Text("Save", color = if (value.text.isNotBlank()) T.accent else T.muted) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = T.text2) } },
    )
}
