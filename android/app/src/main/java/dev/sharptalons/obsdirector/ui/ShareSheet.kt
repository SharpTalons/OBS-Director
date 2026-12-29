package dev.sharptalons.obsdirector.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.Busy
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.ShareOut
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Sharing one clip, from wherever it is asked (its page, a player, a row, Videos, Clip Studio): one sheet with the note to
 * send with it, then Video or Audio only, as that place offers. One sheet over everything.
 */
internal object ShareAsk {
    /** [video]: a file's path or a content: address; null when no video is offered. [made]: it is Clip Studio's export. */
    data class Ask(val r: Recording, val c: Clip, val video: String? = null, val audio: Boolean = true, val made: Boolean = false)

    private val state = MutableStateFlow<Ask?>(null)
    val asking: StateFlow<Ask?> get() = state
    fun open(r: Recording, c: Clip, video: String? = null, audio: Boolean = true, made: Boolean = false) { state.value = Ask(r, c, video, audio, made) }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShareHost() {
    val asking by ShareAsk.asking.collectAsState()
    val a = asking ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = { ShareAsk.dismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        androidx.compose.runtime.key(a) {
            ShareWhatBody(a.c.shortName(), a.c.note, videoSub = if (a.made) "The video as you made it" else "The extracted video as it is on this phone",
                onVideo = a.video?.let { path -> { note: String? ->
                    ShareAsk.dismiss()
                    ShareAsk.copy(context, note)
                    val title = clipTitle(a.r, a.c)
                    if (path.startsWith("content:")) ShareOut.openSaved(context, Uri.parse(path), title, note = note, subject = title)
                    else ShareOut.open(context, File(path), "video/mp4", title, subject = title, note = note)
                } },
                onAudio = if (!a.audio) null else { note: String? ->
                    ShareAsk.dismiss()
                    ShareAsk.copy(context, note)
                    val app = context.applicationContext
                    Busy.launch(scope, "share:" + clipKey(a.r, a.c)) { shareClipAudio(app, a.r, a.c, note) }
                })
        }
    }
}

/** The sheet's words and keys; [onVideo] and [onAudio] get the note to send, null for none. */
@Composable
internal fun ShareWhatBody(name: String, note: String, onVideo: ((String?) -> Unit)?, onAudio: ((String?) -> Unit)?,
                           videoSub: String = "The extracted video as it is on this phone") {
    val settings by Prefs.settings.collectAsState()
    val on = settings.sendNote
    var text by remember { mutableStateOf(note) }
    Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Share or save $name", style = Type.cardTitle.copy(fontSize = 20.sp), modifier = Modifier.semantics { heading() })
            Text("Then pick an app, or Save to phone storage.", style = Type.meta.copy(color = T.text2))
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(T.surfaceHigh).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Switch) { v -> Prefs.update { it.copy(sendNote = v) } },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Send the note with it", style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
                Switch(on, null, colors = switchColors(), thumbContent = { SwitchCheck(on) })
            }
            // (with the switch off the box stays, dimmed: nothing moves)
            OutlinedTextField(text, { text = it.take(2000) }, enabled = on, modifier = Modifier.fillMaxWidth().testTag("shareNote")
                .semantics { contentDescription = "Note to send" },
                placeholder = { Text("Add a note for this share", style = Type.body.copy(color = T.muted)) }, textStyle = Type.bodyLarge, maxLines = 5,
                shape = RoundedCornerShape(16.dp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = T.primary, unfocusedBorderColor = T.outline,
                    disabledBorderColor = T.control, disabledTextColor = T.muted))
            Text("Tap to change it for this share only. The clip's own note stays as it is.", style = Type.meta.copy(color = T.text2))
        }
        RowGroup {
            if (onVideo != null) ActionRow("Video", Icons.Outlined.Movie, tone = Level.video, sub = videoSub, chevron = false, line = false) { onVideo(ShareAsk.note(on, text)) }
            if (onAudio != null) ActionRow("Audio only", Icons.Outlined.Headphones, tone = Level.clipSoft, sub = "The sound with your latest edits", chevron = false, line = false) { onAudio(ShareAsk.note(on, text)) }
        }
    }
}
