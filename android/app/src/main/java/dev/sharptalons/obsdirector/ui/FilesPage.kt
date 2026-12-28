package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.Need
import dev.sharptalons.obsdirector.core.PhoneStorage
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.SavedFiles
import dev.sharptalons.obsdirector.core.StoreSizes
import dev.sharptalons.obsdirector.core.bytesText
import dev.sharptalons.obsdirector.core.sizeWords
import dev.sharptalons.obsdirector.core.storageByKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private fun sizeOf(f: File, keep: (File) -> Boolean = { true }): Long =
    if (!f.exists()) 0L else f.walkTopDown().filter { it.isFile && keep(it) }.sumOf { it.length() }

/** How much each part of OBS Director's own storage holds on this phone, read from its folders. */
private fun sizes(context: android.content.Context): StoreSizes {
    val files = context.filesDir
    val videos = File(files, "videos")
    return StoreSizes(
        videos = sizeOf(videos) { !it.name.startsWith("photo-") && !it.name.endsWith(".json") },
        sessions = sizeOf(File(files, "sessions")) + sizeOf(File(files, "aac")),
        clips = sizeOf(File(files, "clipaudio")) + sizeOf(File(files, "repaired")),
        studio = sizeOf(videos) { it.name.startsWith("photo-") } + sizeOf(File(context.cacheDir, "studio")) + sizeOf(File(files, "studio")),
        lists = sizeOf(File(files, "exports")),
    )
}

/** Each kind's colour, the same on its row's icon and its part of the bar. */
private fun kindLook(id: String): Pair<ImageVector, Tint> = when (id) {
    "videos" -> Icons.Outlined.Videocam to Level.video
    "sessions" -> Icons.Outlined.Headphones to Level.session
    "clips" -> Icons.Outlined.ContentCut to Level.clip
    "studio" -> Icons.Outlined.Movie to Level.words
    else -> Icons.AutoMirrored.Outlined.List to Tints.neutral
}

/**
 * Files, reached from Settings › Storage and backup (Back goes there): the total used, one bar by kind, the room still
 * free, then each kind with its size (a tap goes where those things live, if there is such a place), the one folder
 * everything is saved in with Change (and, while that is Download, the key that asks for the main folder), and a note.
 */
@Composable
internal fun FilesPage(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val settings by Prefs.settings.collectAsState()
    val pickFolder = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { SavedFiles.choose(context, uri); dev.sharptalons.obsdirector.core.Director.toast("Saved files now go to " + SavedFiles.chosenFolder(context)) }
    }
    // read off the main thread when the page opens, and again each time it comes back (after the folder picker, say)
    var read by remember { mutableStateOf<Triple<StoreSizes, PhoneStorage.Space, String>?>(null) }
    var again by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { again++; onPauseOrDispose { } }
    val permissions = rememberPermissionAsk()
    val access = Need.FILES in permissions.allowed
    LaunchedEffect(again, settings.filesTree, access) {
        read = withContext(Dispatchers.IO) { Triple(sizes(context), PhoneStorage.read(context), SavedFiles.chosenFolder(context)) }
    }
    val s = read?.first
    val free = read?.second ?: PhoneStorage.Space(0, 0)
    val kinds = s?.let { storageByKind(it, settings.keepDays) }.orEmpty()
    val total = kinds.sumOf { it.bytes }
    Column(Modifier.semantics { paneTitle = "Files" }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PageHead("Files", onBack)
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.semantics(mergeDescendants = true) { }) {
            Text(if (s == null) "…" else if (total == 0L) "Nothing saved yet" else sizeWords(total), style = Type.display.copy(fontSize = if (total == 0L) 28.sp else 36.sp, lineHeight = 42.sp))
            if (total > 0L) Text("  used by OBS Director", style = Type.bodyLarge.copy(color = T.text2), modifier = Modifier.padding(bottom = 6.dp))
        }
        // one bar by kind, in the rows' colours
        Row(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(T.surface2).clearAndSetSemantics { }) {
            kinds.filter { it.share > 0f }.forEach { k -> Box(Modifier.weight(k.share.coerceAtLeast(0.01f)).fillMaxHeight().background(kindLook(k.id).second.ink)) }
            val rest = 1f - kinds.sumOf { it.share.toDouble() }.toFloat()
            if (rest > 0.001f || total == 0L) Box(Modifier.weight(if (total == 0L) 1f else rest).fillMaxHeight())
        }
        if (free.totalBytes > 0) Text("${bytesText(free.freeBytes)} still free on this phone", style = Type.support.copy(color = if (free.low) T.warning else T.text2))
        Column(Modifier.padding(top = 8.dp)) {
            kinds.forEachIndexed { i, k ->
                if (i > 0) Box(Modifier.fillMaxWidth().padding(start = 40.dp).height(1.dp).background(T.rule))
                val target = when (k.id) { "videos" -> "videos"; "sessions", "clips" -> "recordings"; else -> null }
                val (icon, tint) = kindLook(k.id)
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).then(if (target != null) Modifier.clickable(role = Role.Button) { onOpen(target) } else Modifier)
                    .semantics(mergeDescendants = true) { }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(icon, null, tint = tint.ink, modifier = Modifier.size(24.dp))
                    Column(Modifier.weight(1f)) {
                        Text(k.name, style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium))
                        Text(k.line, style = Type.support.copy(color = T.text2))
                    }
                    Text(sizeWords(k.bytes), style = Type.figure.copy(fontWeight = FontWeight.SemiBold))
                    if (target != null) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = T.text2)
                }
            }
        }
        Text("Save everything in", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.text2), modifier = Modifier.padding(top = 12.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(T.surface).padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Outlined.Folder, null, tint = T.text2, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                val where = read?.third.orEmpty()
                Text(where.substringBefore(" › OBS Director"), style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium))
                Text("› OBS Director", style = Type.support.copy(color = T.text2))
            }
            Text("Change", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.onSecondaryContainer),
                modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(T.secondaryContainer)
                    .clickable(role = Role.Button, onClickLabel = "Change the folder") { pickFolder.launch(null) }.padding(horizontal = 18.dp).wrapContentHeight())
        }
        val toDownload = settings.filesTree.isEmpty() && !access
        if (toDownload) Text("Move it to the main folder", textAlign = TextAlign.Center,
            style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button) { permissions.ask(Need.FILES) }.wrapContentHeight())
        if (settings.filesTree.isNotEmpty()) Text("Use the main folder instead", textAlign = TextAlign.Center,
            style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button) { SavedFiles.forget(context) }.wrapContentHeight())
        SaidOnReturn(permissions)
        Text(when {
            settings.filesTree.isNotEmpty() -> "Saved files go to the folder you chose."
            toDownload -> "Videos show in the phone's Gallery. In a file app, look in Download › OBS Director."
            else -> "Videos show in the phone's Gallery. In a file app, open OBS Director in the phone's storage."
        }, textAlign = TextAlign.Center,
            style = Type.support.copy(color = T.text2), modifier = Modifier.fillMaxWidth().padding(top = 8.dp, start = 8.dp, end = 8.dp))
    }
}
