package dev.sharptalons.obsdirector.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import dev.sharptalons.obsdirector.core.CaptionEditor
import dev.sharptalons.obsdirector.core.CaptionLine
import dev.sharptalons.obsdirector.core.CaptionMaker
import dev.sharptalons.obsdirector.core.CaptionTracks
import dev.sharptalons.obsdirector.core.Captions
import dev.sharptalons.obsdirector.core.LanguageStore
import dev.sharptalons.obsdirector.core.Languages
import dev.sharptalons.obsdirector.core.TrackRow
import dev.sharptalons.obsdirector.core.TrackState
import dev.sharptalons.obsdirector.core.TranslateNative
import dev.sharptalons.obsdirector.core.Translator

internal const val COMPUTER_MADE = "A computer made this translation. Have someone who speaks it read it before you share."
private val SECOND = androidx.compose.ui.graphics.Color(0xFFFFDF8F)

internal fun secondSupported() = TranslateNative.supported && !TranslateNative.cantRun.value

/** The languages of these captions, as chips: the first, each second one, and the key that adds one. */
@Composable
internal fun LanguageChips(captions: Captions, chosen: String?, onChoose: (String?) -> Unit, onAdd: () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        LanguageChip(Languages.name(captions.language), chosen == null) { onChoose(null) }
        captions.tracks.forEach { t -> LanguageChip(Languages.name(t.lang), chosen == t.lang) { onChoose(t.lang) } }
        Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).border(1.dp, T.outline, RoundedCornerShape(24.dp))
            .clickable(role = Role.Button, onClick = onAdd).semantics { contentDescription = "Add a language" }.padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center) { Text("+ Language", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.SemiBold)) }
    }
}

@Composable
private fun LanguageChip(name: String, on: Boolean, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(if (on) T.primary else T.surface2)
        .selectable(on, role = Role.Tab, onClick = onClick).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        Text(name, style = Type.body.copy(color = if (on) T.onPrimary else T.text, fontWeight = FontWeight.SemiBold))
    }
}

/** A language that can be added: [bytes] still to download (0: ready). */
internal data class Choice(val code: String, val name: String, val own: String, val directions: List<String>, val bytes: Long)

/** Those that can be added to [c], the downloaded ones first, then by name. */
internal fun choices(c: Captions, all: Map<String, LanguageStore.Direction>): List<Choice> {
    val english = listOf(Languages.Language("en", "English", "English"))
    return (english + Languages.targets).mapNotNull { l ->
        if (c.tracks.any { it.lang == l.code }) return@mapNotNull null
        val need = Languages.directions(c.language, l.code) ?: return@mapNotNull null
        Choice(l.code, l.name, l.own, need, need.filter { all[it]?.ready != true }.sumOf(LanguageStore::bytes))
    }.sortedWith(compareBy<Choice> { it.bytes > 0 }.thenBy { it.name })
}

@Composable
internal fun AddLanguageSheet(c: Captions, onDismiss: () -> Unit, onPick: (Choice) -> Unit) {
    val all by LanguageStore.all.collectAsState()
    var query by remember { mutableStateOf("") }
    val list = choices(c, all).filter { ch ->
        val q = Languages.plain(query.trim())
        Languages.plain(ch.name).contains(q) || Languages.plain(ch.own).contains(q)
    }
    MockSheet(onDismiss, scroll = false) {
        SheetTitle("Add a language", "Translated from ${Languages.name(c.language)} on this phone.")
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().semantics { contentDescription = "Search languages" }, singleLine = true,
            shape = RoundedCornerShape(28.dp), placeholder = { Text("Search languages", color = T.muted) },
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = T.primary, unfocusedBorderColor = T.control, focusedTextColor = T.text, unfocusedTextColor = T.text, cursorColor = T.primary))
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 460.dp)) {
            if (list.isEmpty()) item {
                Text(if (query.isBlank()) "Can't translate from ${Languages.name(c.language)} yet." else "No language called “${query.trim()}”.",
                    style = Type.body.copy(color = T.text2), modifier = Modifier.padding(vertical = 12.dp))
            }
            items(list, key = { it.code }) { ch ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClickLabel = if (ch.bytes == 0L) "Add" else "Download and add") { onPick(ch) },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(ch.name, style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium))
                        // (kept apart from the size: a right-to-left name would turn it round)
                        Text((if (ch.own != ch.name) "\u2068${ch.own}\u2069 · " else "") + if (ch.bytes == 0L) "On this phone" else LanguageStore.size(ch.bytes),
                            style = Type.body.copy(color = T.text2))
                    }
                    if (ch.bytes > 0) LanguageKey("Download", "Download ${ch.name}", filled = true) { onPick(ch) }
                }
            }
        }
    }
}

/** What stands between a second language and its translation, with the key that helps. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TrackNotice(c: Captions, lang: String, named: Boolean = false) {
    val all by LanguageStore.all.collectAsState()
    val status by Translator.now.collectAsState()
    val name = Languages.name(lang)
    val need = Languages.directions(c.language, lang)
    val pending = remember(c, lang) { CaptionTracks.pending(c, lang).isNotEmpty() }
    val missing = need?.filter { all[it]?.ready != true }.orEmpty()
    val coming = missing.filter { all[it]?.coming == true }
    val failed = missing.firstNotNullOfOrNull { all[it]?.takeIf { d -> d.why != null } }
    val s = status[c.clip to lang]
    // what holds it, looked at again each second while the page waits
    val hold by produceState<dev.sharptalons.obsdirector.core.CaptionHold?>(null, c.clip, lang, status) {
        while (true) { value = CaptionMaker.translationHold(c.clip, lang); kotlinx.coroutines.delay(1_000) }
    }
    val cancel = Triple("Cancel", "Cancel translating into $name") { Translator.cancel(c.clip, lang) }
    val asked = Translator.isAsked(c.clip, lang)
    val cantRun by dev.sharptalons.obsdirector.core.TranslateNative.cantRun.collectAsState()
    // a reason the translator gave; the two that wait are said below, with what holds them
    val trouble = s?.why?.takeIf { it != Translator.NO_MEMORY && it != Translator.NO_ROOM }
    val (words, keys) = when {
        need == null -> "Can't translate from ${Languages.name(c.language)} into $name." to emptyList()
        !pending -> return
        coming.isNotEmpty() -> "Downloading $name · ${coming.sumOf { all[it]!!.got } * 100 / coming.sumOf(LanguageStore::bytes).coerceAtLeast(1)}%" to
            listOf(Triple("Cancel", "Cancel the $name download") { LanguageStore.cancel(missing) })
        failed != null -> (failed.why!! + if (failed.mobile) ". The download waits for Wi-Fi" else "") to listOfNotNull(
            Triple("Try again", "Try the $name download again") { LanguageStore.download(missing) },
            if (failed.mobile) Triple("Use mobile data", "Use mobile data for $name") { LanguageStore.download(missing, true) } else null)
        cantRun -> dev.sharptalons.obsdirector.core.TranslateNative.CANT_RUN to emptyList()
        trouble != null -> trouble to listOf(
            if (missing.isNotEmpty()) Triple("Download", "Download $name") { LanguageStore.download(missing); Translator.tryAgain(c.clip, lang) }
            else Triple("Try again", "Try translating again") { Translator.tryAgain(c.clip, lang) })
        missing.isNotEmpty() -> "$name isn't on this phone · ${LanguageStore.size(missing.sumOf(LanguageStore::bytes))}" to
            listOf(Triple("Download", "Download $name") { LanguageStore.download(missing) })
        s?.working == true -> "Translating…" to listOf(cancel)
        Translator.isStopped(c.clip, lang) -> "Not translated" to listOf(Triple("Translate now", "Translate into $name now") { Translator.force(c.clip, lang) })
        // in the same words as captions, with their keys
        else -> (hold?.why ?: s?.why ?: "Waiting to translate") to listOfNotNull(
            Triple("Translate now", "Translate into $name now") { Translator.force(c.clip, lang) }.takeIf { hold?.canForce == true || s?.why != null },
            cancel.takeIf { asked })
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        // (on the clip's page the words say which language they are about)
        Text(if (named && name !in words) "$name: $words" else words, style = Type.body.copy(color = T.text2))
        if (coming.isNotEmpty()) LinearProgressIndicator(
            { coming.sumOf { all[it]!!.got }.toFloat() / coming.sumOf(LanguageStore::bytes).coerceAtLeast(1) },
            Modifier.fillMaxWidth().padding(vertical = 4.dp), color = T.primary, trackColor = T.raised)
        if (keys.isNotEmpty()) FlowRow { keys.forEach { (label, says, act) -> LanguageKey(label, says) { act() } } }
    }
}

/** True the first time a translation is ever shown, and never again. */
internal fun firstTranslation(context: Context): Boolean {
    val p = context.getSharedPreferences("translate", Context.MODE_PRIVATE)
    if (p.getBoolean("noticed", false)) return false
    p.edit { putBoolean("noticed", true) }
    return true
}

@Composable
private fun translationStyle(lang: String) = Type.bodyLarge.copy(color = SECOND,
    textDirection = if (Languages.isRightToLeft(lang)) TextDirection.Rtl else TextDirection.Ltr)

/** The second language's lines: the first language small above each, its translation, and play. No times to change here. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TrackList(c: Captions, lang: String, rows: List<TrackRow>, current: Int, following: Boolean, playing: Boolean,
                       onScrolled: () -> Unit, onOpen: (String) -> Unit, onPlay: (TrackRow) -> Unit, onAgain: (String) -> Unit, onKeep: (String) -> Unit,
                       modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // said once, at first use
    var first by remember { mutableStateOf(false) }
    val anyMade = rows.any { it.line != null }
    LaunchedEffect(anyMade) { if (anyMade && firstTranslation(context)) first = true }
    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) { if (dragged) onScrolled() }
    LaunchedEffect(current, following, playing) {
        if (!following || current < 0) return@LaunchedEffect
        val at = current + 1
        val seen = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == at }
        if (seen != null && seen.offset >= 0 && seen.offset + seen.size <= list.layoutInfo.viewportEndOffset) return@LaunchedEffect
        list.animateScrollToItem((at - 1).coerceAtLeast(0))
    }
    LazyColumn(modifier.fillMaxWidth(), list, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        item(key = "notes") {
            Column {
                if (first) Text(COMPUTER_MADE, style = Type.body.copy(color = T.warning), modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
                TrackNotice(c, lang)
            }
        }
        itemsIndexed(rows, key = { _, r -> r.key }) { i, row ->
            val on = i == current
            val shape = RoundedCornerShape(if (i == 0) 20.dp else 8.dp)
            val english = CaptionTracks.words(row.of, c.language)
            Column(Modifier.fillMaxWidth().clip(shape).background(if (on) CaptionColors.row else T.surface)
                .then(if (on) Modifier.border(2.dp, CaptionColors.mint, shape) else Modifier)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).heightIn(min = 56.dp).clickable(role = Role.Button, onClickLabel = "Change it", enabled = row.line != null) { onOpen(row.line!!.id) }
                        .clearAndSetSemantics {
                            contentDescription = "${hms(row.fromMs)}, $english. ${row.line?.text ?: "Not translated yet"}" +
                                if (row.state == TrackState.STALE) ". ${Languages.name(c.language)} changed" else ""
                            role = Role.Button; selected = on
                            if (row.line != null) onClick("Change it") { onOpen(row.line.id); true }
                        }.padding(start = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(hms(row.fromMs), style = Type.body.copy(fontSize = 13.sp, color = T.muted, fontFeatureSettings = "tnum"), modifier = Modifier.widthIn(min = 44.dp))
                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                            Text(english, style = Type.meta.copy(color = T.text2), modifier = Modifier.fillMaxWidth())
                            val text = row.line?.text
                            when {
                                text == null -> Text("Not translated yet", style = Type.body.copy(color = T.muted))
                                text.isEmpty() -> Text("No words", style = Type.body.copy(color = T.muted))
                                else -> Text(text, style = translationStyle(lang), modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { onPlay(row) }.semantics { contentDescription = "Play this line, ${hms(row.fromMs)}" },
                        contentAlignment = Alignment.Center) { Icon(Icons.Outlined.PlayArrow, null, tint = T.text2) }
                }
                if (row.state == TrackState.STALE) Stale(Languages.name(c.language), { onAgain(row.line!!.id) }, { onKeep(row.line!!.id) })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Stale(source: String, again: () -> Unit, keep: () -> Unit) {
    Column(Modifier.padding(start = 14.dp, end = 8.dp)) {
        Text("$source changed", style = Type.body.copy(color = Tints.amber.ink, fontWeight = FontWeight.SemiBold))
        FlowRow {
            LanguageKey("Translate again", "Translate this sentence again", onClick = again)
            LanguageKey("Keep mine", "Keep my translation", onClick = keep)
        }
    }
}

/** The open second caption: its words. Its times follow the first language's lines. */
@Composable
internal fun TrackEditor(c: Captions, lang: String, row: TrackRow, ed: CaptionEditor, onAgain: () -> Unit, onKeep: () -> Unit, modifier: Modifier = Modifier) {
    val line = row.line ?: return
    val source = Languages.name(c.language)
    var field by remember(line.id) { mutableStateOf(TextFieldValue(line.text, TextRange(line.text.length))) }
    // changed from outside the box (undo, translated again)
    if (field.text.trim() != line.text) field = TextFieldValue(line.text, TextRange(line.text.length))
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Lab(source)
        Text(CaptionTracks.words(row.of, c.language), style = Type.body.copy(color = T.text2))
        Lab(Languages.name(lang))
        OutlinedTextField(field, { now ->
            field = now
            ed.edit("track:${line.id}") { CaptionTracks.edit(it, lang, line.id, now.text.replace('\n', ' ').trim()) }
        }, Modifier.fillMaxWidth().semantics { contentDescription = "${Languages.name(lang)} words" }, minLines = 2, shape = RoundedCornerShape(16.dp),
            textStyle = Type.body.copy(fontSize = 19.sp, lineHeight = 26.sp, textDirection = if (Languages.isRightToLeft(lang)) TextDirection.Rtl else TextDirection.Ltr),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = T.primary, unfocusedBorderColor = T.control, focusedTextColor = T.text, unfocusedTextColor = T.text, cursorColor = T.primary))
        if (row.state == TrackState.STALE) Stale(source, onAgain, onKeep)
        Text("Times follow $source", style = Type.meta.copy(color = T.text2))
    }
}
