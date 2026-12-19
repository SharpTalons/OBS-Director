package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.sharptalons.obsdirector.core.SavedFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** How much each part of OBS Director's own storage holds on this phone, in bytes. */
private data class FileSizes(val videos: Long, val clips: Long, val sessions: Long, val lists: Long, val studio: Long) {
    val total get() = videos + clips + sessions + lists + studio
}

private fun sizeOf(f: File, keep: (File) -> Boolean = { true }): Long =
    if (!f.exists()) 0L else f.walkTopDown().filter { it.isFile && keep(it) }.sumOf { it.length() }

private fun sizes(context: android.content.Context): FileSizes {
    val files = context.filesDir
    val videos = File(files, "videos")
    return FileSizes(
        videos = sizeOf(videos) { !it.name.startsWith("photo-") && !it.name.endsWith(".json") },
        clips = sizeOf(File(files, "clipaudio")) + sizeOf(File(files, "repaired")),
        sessions = sizeOf(File(files, "sessions")) + sizeOf(File(files, "aac")),
        lists = sizeOf(File(files, "exports")),
        studio = sizeOf(videos) { it.name.startsWith("photo-") } + sizeOf(File(context.cacheDir, "studio")),
    )
}

internal fun sizeText(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9)
    bytes >= 1_000_000 -> "${bytes / 1_000_000} MB"
    bytes > 0 -> "${maxOf(1, bytes / 1000)} KB"
    else -> "empty"
}

/**
 * Settings › Files (mock-up F1): the one folder everything is saved in, with Change, and what is
 * inside it, each part with how much it holds.
 */
@Composable
internal fun FilesPage(onChange: () -> Unit, onStandard: (() -> Unit)?, onClose: () -> Unit) {
    val context = LocalContext.current
    val s by produceState<FileSizes?>(null) { value = withContext(Dispatchers.IO) { sizes(context) } }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(T.ground).safeDrawingPadding()) {
            Column(Modifier.fillMaxSize()) {
                PageTop(day = "Settings", title = "Files", onBack = onClose, play = null, playing = false, onMore = null)
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp)) {
                    SectionLabel("Save everything in")
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(T.surface2).padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Icon(Icons.Filled.Folder, null, tint = T.primary, modifier = Modifier.size(24.dp))
                        Column(Modifier.weight(1f)) {
                            Text("OBS Director", style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold))
                            Text(SavedFiles.chosenFolder(context).let { if (it.endsWith("OBS Director")) it else "$it › OBS Director" } +
                                (s?.let { if (it.total > 0) " · " + sizeText(it.total) + " used" else " · nothing saved yet" } ?: ""),
                                style = Type.body.copy(fontSize = 13.sp, color = T.text2))
                        }
                        Box(Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(T.secondaryContainer)
                            .clickable(role = Role.Button, onClick = onChange).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                            Text("Change", style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = T.onSecondaryContainer),
                                modifier = Modifier.padding(vertical = 10.dp))
                        }
                    }
                    if (onStandard != null) Text("Use the standard folders instead", textAlign = TextAlign.Center,
                        style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = T.primary),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onStandard).padding(top = 14.dp))
                    Spacer(Modifier.height(14.dp))
                    SectionLabel("Inside it")
                    val rows = listOf(
                        Triple(Icons.Filled.Movie, SavedFiles.VIDEOS, "Extracted and made videos" to s?.videos),
                        Triple(Icons.AutoMirrored.Filled.VolumeUp, SavedFiles.CLIPS, "Each clip's own sound" to s?.clips),
                        Triple(Icons.Filled.Mic, SavedFiles.SESSIONS, "Full session sound, kept until the auto-delete day" to s?.sessions),
                        Triple(Icons.AutoMirrored.Filled.List, SavedFiles.LISTS, "Lists you sent or saved" to s?.lists),
                        Triple(Icons.Filled.Image, SavedFiles.STUDIO, "Photos, music and the plain extracted videos it keeps" to s?.studio),
                    )
                    Column(Modifier.clip(RoundedCornerShape(24.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        rows.forEach { (icon, name, sub) -> FolderRow(icon, name, sub.first + (sub.second?.let { " · " + sizeText(it) } ?: "")) }
                    }
                    Text("Videos also show in the phone's Gallery and in Files › OBS Director.", textAlign = TextAlign.Center,
                        style = Type.body.copy(fontSize = 13.sp, color = T.text2), modifier = Modifier.fillMaxWidth().padding(top = 16.dp, start = 8.dp, end = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun FolderRow(icon: ImageVector, name: String, sub: String) {
    Row(Modifier.fillMaxWidth().background(T.surface2).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(icon, null, tint = T.primary, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold))
            Text(sub, style = Type.body.copy(fontSize = 13.sp, color = T.text2))
        }
    }
}
