package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.sharptalons.obsdirector.core.CaptionSettings
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LanguageStore
import dev.sharptalons.obsdirector.core.Languages

/** A language's row as it stands: what of it is here, coming, or failed. */
internal data class LanguageRow(
    val language: Languages.Language,
    /** some of it is on this phone */
    val here: Boolean,
    /** only its way into English is */
    val onlyToEnglish: Boolean,
    /** what it takes: on the phone when [here], else what Download fetches */
    val bytes: Long,
    /** null, or how far what is coming is, of [ofBytes] */
    val got: Long? = null, val ofBytes: Long = 0,
    val why: String? = null, val mobile: Boolean = false,
)

internal fun languageRow(l: Languages.Language, all: Map<String, LanguageStore.Direction>, spoken: String): LanguageRow {
    val own = LanguageStore.own(l.code)
    val here = own.filter { all[it]?.ready == true }
    val coming = own.filter { all[it]?.coming == true }
    val failed = own.firstNotNullOfOrNull { all[it]?.takeIf { d -> d.why != null } }
    val forward = "en-${l.code}" in here
    return LanguageRow(l, here.isNotEmpty(), here.isNotEmpty() && !forward,
        if (here.isNotEmpty()) here.sumOf { all.getValue(it).size } else LanguageStore.toFetch(l.code, spoken).filter { all[it]?.ready != true }.sumOf(LanguageStore::bytes),
        if (coming.isEmpty()) null else coming.sumOf { all[it]!!.got }, coming.sumOf(LanguageStore::bytes), failed?.why, failed?.mobile == true)
}

/** Languages for second captions: search, what is on this phone, then all the others. */
@Composable
internal fun LanguagesPage(onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        LanguagesContent(onClose)
    }
}

@Composable
internal fun LanguagesContent(onClose: () -> Unit, first: String = "") {
    var query by rememberSaveable { mutableStateOf(first) }
    val all by LanguageStore.all.collectAsState()
    val spoken by CaptionSettings.language.collectAsState()
    val rows = Languages.search(Languages.targets, query).map { languageRow(it, all, spoken) }
    val here = rows.filter { it.here }
    val others = rows.filter { !it.here }
    Box(Modifier.fillMaxSize().background(T.ground)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", T.text, onClose)
                Text("Languages", style = Type.title, modifier = Modifier.padding(start = 8.dp).semantics { heading() })
            }
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp).semantics { contentDescription = "Search languages" },
                singleLine = true, shape = RoundedCornerShape(28.dp), placeholder = { Text("Search languages", color = T.muted) },
                leadingIcon = { Icon(Icons.Outlined.Search, null, tint = T.text2) },
                trailingIcon = if (query.isEmpty()) null else ({ RoundIcon(Icons.Outlined.Close, "Clear the search", T.text2) { query = "" } }),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = T.primary, unfocusedBorderColor = T.control, focusedTextColor = T.text, unfocusedTextColor = T.text, cursorColor = T.primary))
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (rows.isEmpty()) item(key = "none") {
                    Text("No language called “${query.trim()}”.", style = Type.bodyLarge.copy(color = T.text2),
                        modifier = Modifier.padding(8.dp).semantics { liveRegion = LiveRegionMode.Polite })
                }
                if (here.isNotEmpty()) item(key = "h1") { Header("On this phone") }
                items(here, key = { it.language.code }) { LanguageLine(it, spoken) }
                if (others.isNotEmpty()) item(key = "h2") { Header("All languages") }
                items(others, key = { it.language.code }) { LanguageLine(it, spoken) }
                item(key = "foot") { Text(Languages.NOT_YET, style = Type.body.copy(color = T.text2), modifier = Modifier.padding(start = 8.dp, top = 16.dp, end = 8.dp)) }
            }
            Messages(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(text, style = Type.body.copy(color = T.primary, fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 6.dp).semantics { heading() })
}

@Composable
private fun LanguageLine(row: LanguageRow, spoken: String) {
    val l = row.language
    val big = bigText()
    val sub = buildString {
        if (l.own != l.name) append(l.name).append(" · ")
        when {
            row.got != null -> append("${LanguageStore.size(row.got)} of ${LanguageStore.size(row.ofBytes)}")
            else -> append(LanguageStore.size(row.bytes))
        }
        if (row.onlyToEnglish) append(" · to English only")
    }
    val keys: @Composable () -> Unit = {
        when {
            row.got != null -> LanguageKey("Cancel", "Cancel the ${l.name} download") { LanguageStore.cancel((LanguageStore.own(l.code) + LanguageStore.toFetch(l.code, spoken)).distinct()) }
            row.why != null -> Column(horizontalAlignment = Alignment.End) {
                LanguageKey("Try again", "Try the ${l.name} download again") { LanguageStore.download(LanguageStore.toFetch(l.code, spoken)) }
                if (row.mobile) LanguageKey("Use mobile data", "Use mobile data for ${l.name}") { LanguageStore.download(LanguageStore.toFetch(l.code, spoken), true) }
            }
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                if (!row.here || row.onlyToEnglish)
                    LanguageKey("Download", "Download ${l.name}", filled = true) { LanguageStore.download(LanguageStore.toFetch(l.code, spoken)) }
                if (row.here) LanguageKey("Remove", "Remove ${l.name}") {
                    val freed = LanguageStore.remove(LanguageStore.own(l.code))
                    Director.toast("${l.name} removed · ${LanguageStore.size(freed)} freed")
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(T.surface).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                Text(l.own, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold,
                    textDirection = if (Languages.isRightToLeft(l.code)) TextDirection.Rtl else TextDirection.Ltr))
                Text(sub, style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"))
                if (row.why != null) Text(row.why + if (row.mobile) ". The download waits for Wi-Fi" else "",
                    style = Type.body.copy(color = Tints.amber.ink), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (!big) keys()
        }
        if (row.got != null) LinearProgressIndicator({ row.got.toFloat() / row.ofBytes.coerceAtLeast(1) }, Modifier.fillMaxWidth().padding(vertical = 4.dp),
            color = T.primary, trackColor = T.raised)
        if (big) Box(Modifier.align(Alignment.End)) { keys() }
    }
}

@Composable
internal fun LanguageKey(text: String, says: String, filled: Boolean = false, onClick: () -> Unit) {
    TextButton(onClick, Modifier.heightIn(min = 48.dp).semantics { contentDescription = says },
        colors = if (filled) androidx.compose.material3.ButtonDefaults.textButtonColors(containerColor = T.secondaryContainer) else androidx.compose.material3.ButtonDefaults.textButtonColors()) {
        Text(text, color = if (filled) T.onSecondaryContainer else T.primary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}
