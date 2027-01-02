package dev.sharptalons.obsdirector.ui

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * Settings › Licences: what the app carries and under which terms, as the README lists it. The texts are the files of
 * docs/licenses, packed into the app; nothing is fetched.
 */

internal const val LICENCES = "licences"

/** [notice] is said above the [files]' texts. */
internal class Licence(val id: String, val name: String, val under: String, val notice: String, val files: List<String>)

private const val APACHE = "MediaPipe-Apache-2.0.txt"

internal val LICENCE_LIST = listOf(
    Licence("speech", "Speech engine: whisper.cpp and ggml", "MIT licence",
        "Copyright (c) 2023-2026 The ggml authors.", listOf("whisper.cpp-MIT.txt")),
    Licence("speech-models", "Speech models: Whisper small and Silero voice activity", "MIT licence",
        "Downloaded when you ask for captions.\nWhisper: Copyright (c) 2022 OpenAI.\nSilero VAD: Copyright (c) 2020-present Silero Team.\nBoth under the MIT terms below.",
        listOf("whisper.cpp-MIT.txt")),
    Licence("translator", "Translation engine: Mozilla's translator", "Mozilla Public License 2.0",
        "Changes made to it are published with this app's source. Language models downloaded when you ask for them are Mozilla's, under the same licence.",
        listOf("Translator-MPL-2.0.txt")),
    Licence("translator-parts", "Inside the translator: marian, sentencepiece, ruy, PCRE2 and others", "MIT, Apache 2.0 and BSD licences",
        "", listOf("Translator-third-party.txt")),
    Licence("tracking", "Subject tracking: MediaPipe Tasks Vision, EfficientDet-Lite0 and BlazeFace", "Apache License 2.0", "", listOf(APACHE)),
    Licence("libraries", "Libraries: AndroidX, Jetpack Compose, Media3, Kotlin and ZXing", "Apache License 2.0", "", listOf(APACHE)),
    Licence("font", "Roboto Flex font", "SIL Open Font License 1.1", "", listOf("RobotoFlex-OFL.txt")),
)

@Composable
internal fun LicencesPage(back: (() -> Unit)?) {
    var open by rememberSaveable { mutableStateOf("") }
    Column(Modifier.semantics { paneTitle = "Licences" }) {
        PageHead("Licences", back)
        LICENCE_LIST.forEach { l ->
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button) { open = l.id }.semantics(mergeDescendants = true) { }
                .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(l.name, style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium))
                    Text(l.under, style = Type.support.copy(color = T.text2))
                }
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = T.text2)
            }
        }
    }
    LICENCE_LIST.firstOrNull { it.id == open }?.let { LicenceText(it) { open = "" } }
}

/** One licence's whole text, read off the main thread and drawn a paragraph at a time. */
@Composable
private fun LicenceText(l: Licence, onClose: () -> Unit) {
    val context = LocalContext.current
    val paragraphs by produceState(emptyList<String>(), l.id) {
        value = withContext(Dispatchers.IO) {
            val text = l.files.joinToString("\n\n") { name -> context.assets.open(name).bufferedReader().use { it.readText() } }
            listOf(l.notice).filter { it.isNotEmpty() } + text.replace("\r", "").split("\n\n").filter { it.isNotBlank() }
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(T.ground)) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Box(Modifier.padding(horizontal = 8.dp)) { PageHead(l.under, onClose) }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(paragraphs) { Text(it, style = Type.support.copy(color = T.text)) }
                }
            }
        }
    }
}
