package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.CaptionModel
import dev.sharptalons.obsdirector.core.CaptionNative
import dev.sharptalons.obsdirector.core.CaptionSettings

internal const val CAPTIONS_CANT = "This phone can't generate captions"

/** The settings row's words: "On · British English", "Off"; and on a phone with little memory, that it may be slow. */
internal fun captionsValue(supported: Boolean, on: Boolean, language: String, slow: Boolean = false, cantRun: Boolean = false): String {
    if (!supported) return CAPTIONS_CANT
    if (cantRun) return CaptionNative.CANT_RUN
    val value = if (on) "On · ${CaptionSettings.nameOf(language)}" else "Off"
    return if (slow) "$value · may be slow on this phone" else value
}

/** Automatic captions: on or off, the language, the download, and, once that is here, the other languages. */
@Composable
fun CaptionSetupSheet(onClose: () -> Unit) {
    val on by CaptionSettings.on.collectAsState()
    val language by CaptionSettings.language.collectAsState()
    val model by CaptionModel.now.collectAsState()
    val others by CaptionModel.other.now.collectAsState()
    val cantRun by CaptionNative.cantRun.collectAsState()
    var choosing by rememberSaveable { mutableStateOf(false) }
    // before anything is downloaded the switch stands for what the button will do
    var want by rememberSaveable { mutableStateOf(true) }
    var second by rememberSaveable { mutableStateOf(false) }
    val languageFiles by dev.sharptalons.obsdirector.core.LanguageStore.all.collectAsState()
    if (second) LanguagesPage { second = false }
    MockSheet(onClose, scroll = !choosing) {
        if (choosing) {
            Head("Language", "Back", Icons.AutoMirrored.Outlined.ArrowBack) { choosing = false }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                items(CaptionSettings.languages, key = { it.first }) { (code, name) ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.RadioButton) { CaptionSettings.set(language = code); choosing = false }
                        .semantics(mergeDescendants = true) { selected = code == language }.padding(horizontal = 4.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(name, style = Type.body.copy(fontSize = 16.sp), modifier = Modifier.weight(1f))
                        if (code == language) Icon(Icons.Outlined.Check, null, tint = T.primary)
                    }
                }
            }
            return@MockSheet
        }
        Head("Automatic captions", "Close", Icons.Outlined.Close, onClose)
        if (!CaptionNative.supported || cantRun) {
            Text(if (cantRun) CaptionNative.CANT_RUN else CAPTIONS_CANT, style = Type.body.copy(fontSize = 16.sp))
            return@MockSheet
        }
        Text("OBS Director listens to each new clip on this phone and generates its captions. Nothing is sent to the internet.",
            style = Type.body.copy(fontSize = 15.sp, color = T.text2))
        val fresh = !model.ready && model.percent == null && model.why == null
        Card {
            ToggleRow("Generate captions for new clips", "As soon as the audio is here", if (fresh && !on) want else on) {
                if (fresh && !on) want = it else CaptionSettings.set(on = it)
            }
        }
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Words("Language", CaptionSettings.nameOf(language), Modifier.weight(1f))
                if (others.ready) Key("Change") { choosing = true }
            }
        }
        // the first set-up never offers the second download, only says where it is
        if (model.ready || others.ready || others.percent != null || others.why != null) OtherLanguages(others)
        else Text("Other languages are an extra download, in Settings afterwards", style = Type.body.copy(fontSize = atLeast(12f), color = T.text2))
        val percent = model.percent
        Card {
            when {
                model.ready -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Ready · ${CaptionModel.SIZE} on this phone", style = Type.body.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
                    Key("Remove", "Remove the captions download") { CaptionSettings.set(on = false); CaptionModel.british.remove() }
                }
                percent != null -> Progress("Downloading", percent)
                model.why != null -> Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    Words(model.why!!, when { model.mobile -> "The download waits for Wi-Fi"; model.damaged -> "Download it again"; else -> "What has downloaded is kept" })
                }
                else -> Words("One download, ${CaptionModel.SIZE}", "Over Wi-Fi. After that it works offline")
            }
        }
        if (secondSupported()) Card {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { second = true }, verticalAlignment = Alignment.CenterVertically) {
                Words("Languages for second captions", dev.sharptalons.obsdirector.core.LanguageStore.summary(languageFiles), Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = T.text2)
            }
        }
        fun get(anyNetwork: Boolean) {
            if (fresh) CaptionSettings.set(on = on || want)
            CaptionSettings.download(anyNetwork)
        }
        when {
            model.ready -> {}
            percent != null -> Quiet("Cancel") { CaptionSettings.cancelDownload() }
            model.why != null -> {
                Big("Try again") { get(false) }
                if (model.mobile) Quiet("Use mobile data") { get(true) }
                Quiet("Not now", onClose)
            }
            else -> {
                Big(if (on || want) "Download and turn on" else "Download") { get(false) }
                Quiet("Not now", onClose)
            }
        }
    }
}

/** The second download, with its own bar and keys. */
@Composable
private fun OtherLanguages(state: CaptionModel.State) {
    val percent = state.percent
    Card {
        when {
            state.ready -> Row(verticalAlignment = Alignment.CenterVertically) {
                Words("Other languages", "Ready · ${CaptionModel.SIZE} on this phone", Modifier.weight(1f))
                Key("Remove", "Remove other languages") { CaptionModel.other.remove() }
            }
            percent != null -> Column {
                Progress("Other languages", percent)
                Key("Cancel", "Cancel the other languages download") { CaptionModel.other.cancel() }
            }
            state.why != null -> Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                Words("Other languages", state.why + if (state.mobile) ". The download waits for Wi-Fi" else "")
                Key("Try again") { CaptionModel.other.download() }
                if (state.mobile) Key("Use mobile data") { CaptionModel.other.download(true) }
            }
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                Words("Other languages", "One more download, ${CaptionModel.SIZE}", Modifier.weight(1f))
                Key("Download", "Download other languages") { CaptionModel.other.download() }
            }
        }
    }
}

@Composable
private fun Progress(what: String, percent: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("$what · $percent%", style = Type.body.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium))
        LinearProgressIndicator({ percent / 100f }, Modifier.fillMaxWidth(), color = T.primary, trackColor = T.raised)
    }
}

/** A small key at the end of a card; [says] for a screen reader where its word alone doesn't say which. */
@Composable
private fun Key(text: String, says: String? = null, onClick: () -> Unit) {
    TextButton(onClick, Modifier.heightIn(min = 48.dp).let { m -> if (says == null) m else m.semantics { contentDescription = says } }) {
        Text(text, color = T.primary)
    }
}

@Composable
private fun Head(title: String, closes: String, icon: ImageVector, close: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { SheetTitle(title) }
        RoundIcon(icon, closes, T.text, close)
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(T.surface2).padding(horizontal = 16.dp, vertical = 10.dp)) { content() }
}

@Composable
private fun Words(title: String, sub: String, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(title, style = Type.body.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium))
        Text(sub, style = Type.body.copy(fontSize = atLeast(12f), color = T.text2))
    }
}

/** The sheet's one big button; it grows with large text. */
@Composable
private fun Big(text: String, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(20.dp)).background(T.primary)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(text, style = Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = T.onPrimary), textAlign = TextAlign.Center)
    }
}

@Composable
private fun Quiet(text: String, onClick: () -> Unit) {
    TextButton(onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(text, color = T.primary) }
}
