package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Exports
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.Tag
import kotlinx.coroutines.launch

/*
 * Rename: one page for a clip's name and tags, the same from Monitor's dock and tiles, Clip info, Recordings
 * and the players. It is mounted once by AppShell over everything, so nothing under it (a minute passing, the next clip
 * starting, the connection dropping, the screen turning) closes it or loses what was typed.
 */

/** Which clip's note sheet is open, and what has been typed in it so far. Lives as long as the app does. */
internal object NoteAsk {
    /** [voice]: opened on Monitor's own path, where the mic stays beside the note as before. */
    data class For(val file: String, val clipId: String, val voice: Boolean = false)

    /** What the sheet holds while it is open; [order] is the tags' order, worked out once as it opens. */
    class Draft(val note0: String, val tags0: List<String>, note: String, tags: List<String>, order: List<String>) {
        var note by mutableStateOf(note)
        var tags by mutableStateOf(tags)
        var order by mutableStateOf(order)
        var typed by mutableStateOf("")
        var adding by mutableStateOf(false)
        val changed get() = noteChanged(note0, tags0, note, tags, if (adding) typed else "")
    }

    var open by mutableStateOf<For?>(null); private set
    internal var draft: Draft? = null; private set
    /** Clips noted while the sheet went through a session, so "Next clip without a note" doesn't come back to them. */
    internal val noted = mutableSetOf<String>()

    fun open(file: String, clipId: String, voice: Boolean = false) {
        if (open?.clipId != clipId) draft = null
        if (open == null) noted.clear()
        open = For(file, clipId, voice)
    }

    /** Closed without saving: the clip just made, still waiting for its note, gets its end marker now, as the dock's Skip did. */
    fun close() {
        val id = open?.clipId
        open = null; draft = null; noted.clear()
        if (id != null && Director.noteFor.value?.second?.id == id) Director.skipNote()
    }

    /** The draft for [c], made the first time the sheet shows it. */
    internal fun draftFor(c: Clip, used: List<String>): Draft = draft ?: run {
        val all = distinctTags(Tag.entries.map { it.id } + c.tags + used)
        // a clip saved as a copy has a name of its own; the rest go by their note
        val name = c.title.ifBlank { c.note }
        Draft(name, c.tags, name, c.tags, tagOrder(c.tags, all)).also { draft = it }
    }

    internal fun moveTo(file: String, clipId: String) { draft = null; open = open?.copy(file = file, clipId = clipId) ?: For(file, clipId) }
}

/**
 * Saves a note on its own clip: the clip just made, still waiting for its note, gets its end marker with the note in OBS
 * (Director.saveNote); any other clip, also one whose marker minute is over or after the next clip began, is updated
 * where it is, read fresh from the store so nothing else on it is lost.
 */
internal fun saveClipNote(file: String, clipId: String, note: String, tags: List<String>): Boolean {
    if (Director.noteFor.value?.second?.id == clipId) { Director.saveNote(note, tags); return true }
    val c = ClipStore.recordings.value.firstOrNull { it.file == file }?.clips?.firstOrNull { it.id == clipId } ?: return false
    val made = renamed(c, note).copy(tags = tags)
    ClipStore.updateClip(file, made)
    Director.toast(made.shortName() + " saved")
    return true
}

/** [c] called [name]: its own name where it has one, else its note. */
internal fun renamed(c: Clip, name: String): Clip = if (c.title.isBlank()) c.copy(note = name.trim()) else c.copy(title = name.trim())

/** AppShell's one place for the note sheet. */
@Composable
internal fun NoteSheetHost() {
    val ask = NoteAsk.open ?: return
    val all by ClipStore.recordings.collectAsState()
    val r = all.firstOrNull { it.file == ask.file }
    val c = r?.clips?.firstOrNull { it.id == ask.clipId }
    // the clip went (deleted elsewhere): nothing to write on
    if (r == null || c == null) { LaunchedEffect(ask) { NoteAsk.close() }; return }
    NoteSheet(r, c, all, ask.voice)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteSheet(r: Recording, c: Clip, all: List<Recording>, voice: Boolean) {
    val used = remember(all) { all.flatMap { rec -> rec.clips.flatMap { it.tags } } }
    val d = NoteAsk.draftFor(c, used)
    var asking by remember(c.id) { mutableStateOf(false) }
    // words still coming from a hold on the mic: Save, Next and closing wait for them (at most 1.5 s)
    val voiceHold = remember(c.id) { VoiceHold() }
    var waiting by remember(c.id) { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun afterWords(act: () -> Unit) {
        if (!voiceHold.finishing) { act(); return }
        if (waiting) return
        waiting = true
        scope.launch { voiceHold.words(); waiting = false; act() }
    }
    var voiceSays by remember(c.id) { mutableStateOf("") }
    val playback by ClipPlayer.playback.collectAsState()
    val key = clipKey(r, c)
    val playing = playback.playing && playback.key == key
    val session = remember(r) { r.clips.sortedBy { it.startMs } }
    val next = nextWithoutNote(session, c.id, { it.id }, { it.note }, NoteAsk.noted)
    val place = placeIn(session, c.id) { it.id }

    fun save(): Boolean {
        val tags = tagsToSave(d.tags, if (d.adding) d.typed else "")
        return saveClipNote(r.file, c.id, d.note, tags)
    }
    val fileName = remember(r, c, d.note) { Exports.clipFileName(r, renamed(c, d.note)) }
    BoxSheet("Rename", null, full = true, onClose = { NoteAsk.close() }, closeName = "Close Rename",
        closeAtStart = true, onCloseAsk = if (d.changed || voiceHold.finishing) ({ asking = true }) else null,
        head = {
            // play the clip under the sheet, to hear what to write
            Box(Modifier.size(48.dp).clip(CircleShape).background(T.secondaryContainer)
                .clickable(role = Role.Button) { if (playing) ClipPlayer.stop() else playClip(r, c, key) }
                .semantics { contentDescription = if (playing) "Stop" else "Play ${c.shortName()}" }, contentAlignment = Alignment.Center) {
                Icon(if (playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, null, tint = T.onSecondaryContainer)
            }
            Text(if (waiting) "Saving…" else "Save", style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = T.onPrimary),
                modifier = Modifier.heightIn(min = 48.dp).clip(CircleShape).background(T.primary)
                    .clickable(role = Role.Button, onClickLabel = "Save") { afterWords { if (save()) NoteAsk.close() } }.padding(horizontal = 22.dp).wrapContentHeight())
        },
        foot = if (next == null && place == null) null else ({
            // saves this one and moves on, so a whole service is named in one go
            val nextKey = @Composable {
                if (next != null) Text("Next clip without a name ›", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary),
                    modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button) {
                        afterWords { if (save()) { NoteAsk.noted += c.id; NoteAsk.moveTo(r.file, next.id) } }
                    }.padding(horizontal = 8.dp).wrapContentHeight())
            }
            // with large text the two stack, so neither is squeezed out
            if (bigText()) Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                if (place != null) Text(place, style = Type.body.copy(color = T.text2))
                nextKey()
            } else Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(place ?: "", style = Type.body.copy(color = T.text2), modifier = Modifier.weight(1f))
                nextKey()
            }
        })) {
        BoxLabel("Name")
        NoteField(d, c.id, voice, voiceHold) { voiceSays = it }
        if (voiceSays.isNotEmpty()) Text(voiceSays, style = Type.small, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(T.surfaceHigh).padding(horizontal = 18.dp, vertical = 14.dp)
            .semantics(mergeDescendants = true) { }) {
            Text("Its files will be called", style = Type.meta.copy(color = T.text2))
            Text(fileName, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
        }
        BoxLabel("Tags")
        TagGroup(d.order, state = { t -> if (hasTag(d.tags, t)) ToggleableState.On else ToggleableState.Off },
            onTap = { t -> d.tags = if (hasTag(d.tags, t)) d.tags.filterNot { tagLabel(it).equals(tagLabel(t), ignoreCase = true) } else d.tags + t },
            typed = d.typed, onTyped = { d.typed = it }, adding = d.adding, onAdding = { d.adding = it },
            onAdd = { typed -> withNewTag(d.order, typed)?.let { (order, t) -> d.order = order; if (!hasTag(d.tags, t)) d.tags = d.tags + t }; d.typed = ""; d.adding = false })
    }
    if (asking) BoxSheet("Keep changes?", "Your changes to ${c.shortName()} aren't saved yet.", onClose = { asking = false },
        main = BoxKey(if (waiting) "Saving…" else "Save") { afterWords { asking = false; if (save()) NoteAsk.close() } },
        second = BoxKey("Discard") { asking = false; NoteAsk.close() }) {}
}

/** The name: a box of up to three lines that grows, the keyboard open on it; the count shows from 100 of the 140 on. */
@Composable
private fun NoteField(d: NoteAsk.Draft, clipId: String, voice: Boolean, voiceHold: VoiceHold, onVoice: (String) -> Unit) {
    val focus = remember(clipId) { FocusRequester() }
    LaunchedEffect(clipId) { runCatching { focus.requestFocus() } }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(20.dp)).border(1.dp, T.primary, RoundedCornerShape(20.dp)).padding(start = 18.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
                if (d.note.isEmpty()) Text("What happens in this clip?", style = Type.bodyLarge.copy(color = T.text2))
                BasicTextField(d.note, { d.note = it.take(140) }, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Name" },
                    textStyle = Type.bodyLarge.copy(color = T.text), maxLines = 3, cursorBrush = SolidColor(T.primary),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            }
            if (voice) VoiceButton(onText = { t -> d.note = (if (d.note.isBlank()) t else "${d.note} $t").take(140) }, onStatus = onVoice, outlined = false, voiceHold = voiceHold)
        }
        if (d.note.length >= 100) Text("${d.note.length} / 140", style = Type.small.copy(color = if (d.note.length >= 140) T.warning else T.text2),
            modifier = Modifier.align(Alignment.End).padding(end = 8.dp))
    }
}

/**
 * The tags as one wrapped group, 8 dp apart both ways: chips 40 dp high (48 dp to touch), on ones filled with a tick,
 * some-of ones (several clips) with a dash, the rest outlined, and last "+ New tag", which becomes a field with Add in
 * the same place. [order] doesn't change while tapping.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagGroup(order: List<String>, state: (String) -> ToggleableState, onTap: (String) -> Unit, typed: String, onTyped: (String) -> Unit,
                      adding: Boolean, onAdding: (Boolean) -> Unit, onAdd: (String) -> Unit) {
    // each chip is 40 dp inside a 48 dp touch box, so rows stand 0 dp apart: the 4 + 4 dp of the boxes is the 8 dp the eye sees,
    // the same as between two chips side by side
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
        order.forEach { t -> TagChip(tagLabel(t), state(t)) { onTap(t) } }
        if (!adding) Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { onAdding(true) }, contentAlignment = Alignment.Center) {
            Row(Modifier.heightIn(min = 40.dp).drawBehind {
                drawRoundRect(T.outline, cornerRadius = CornerRadius(12.dp.toPx()),
                    style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
            }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.Add, null, tint = T.primary, modifier = Modifier.size(18.dp))
                Text("New tag", style = Type.body.copy(fontWeight = FontWeight.Medium, color = T.primary))
            }
        } else {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            // 4 dp above and below, as the chips' touch boxes have, so the field stands the same 8 dp from the row above
            Row(Modifier.widthIn(min = 220.dp).fillMaxWidth().padding(vertical = 4.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).border(2.dp, T.primary, RoundedCornerShape(14.dp))
                .padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (typed.isEmpty()) Text("New tag, such as Sermon", style = Type.body.copy(color = T.text2), maxLines = 1)
                    BasicTextField(typed, { onTyped(it.take(24)) }, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "New tag" },
                        singleLine = true, textStyle = Type.body.copy(color = T.text), cursorBrush = SolidColor(T.primary),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (typed.isNotBlank()) onAdd(typed) else onAdding(false) }))
                }
                Text("Add", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = if (typed.isNotBlank()) T.onPrimary else T.muted),
                    modifier = Modifier.heightIn(min = 40.dp).clip(CircleShape).background(if (typed.isNotBlank()) T.primary else T.raised)
                        .clickable(enabled = typed.isNotBlank(), role = Role.Button, onClickLabel = "Add the tag") { onAdd(typed) }.padding(horizontal = 18.dp).wrapContentHeight())
            }
        }
    }
}

@Composable
private fun TagChip(label: String, state: ToggleableState, onClick: () -> Unit) {
    val on = state != ToggleableState.Off
    Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).triStateToggleable(state, role = Role.Checkbox, onClick = onClick), contentAlignment = Alignment.Center) {
        Row(Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(12.dp)).background(if (on) T.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .border(1.dp, if (on) T.secondaryContainer else T.outlineVariant, RoundedCornerShape(12.dp))
            // the same width ticked or not (10 + tick 18 + 6 + 16 = 25 + 25), so tapping one never moves the others
            .padding(start = if (on) 10.dp else 25.dp, end = if (on) 16.dp else 25.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val ink = if (on) T.onSecondaryContainer else T.text
            if (state == ToggleableState.On) Icon(Icons.Outlined.Check, null, tint = ink, modifier = Modifier.size(18.dp))
            if (state == ToggleableState.Indeterminate) Icon(Icons.Outlined.Remove, null, tint = ink, modifier = Modifier.size(18.dp))
            Text(label, style = Type.body.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = ink), maxLines = 1)
        }
    }
}

/**
 * Tag on several chosen clips at once: the same tag group without the note. A tag on all of them is ticked, on some has a
 * dash; a tap puts it on all of them (or takes it off all). Each tap is kept at once, as before; Done closes.
 */
@Composable
internal fun TagChosenSheet(chosen: List<Pair<Recording, Clip>>, tags: List<String>, onDone: () -> Unit) {
    val recs by ClipStore.recordings.collectAsState()
    val now = chosen.map { (r, c) -> recs.firstOrNull { it.file == r.file }?.clips?.firstOrNull { it.id == c.id } ?: c }
    // the order is worked out once: tags on all first, then on some, then the rest
    var order by remember { mutableStateOf(distinctTags(tags.sortedBy { t -> when (tagOn(now, t)) { true -> 0; null -> 1; false -> 2 } })) }
    var typed by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    fun set(t: String, on: Boolean) = chosen.zip(now).forEach { (x, c) ->
        val tags2 = if (on) (if (hasTag(c.tags, t)) c.tags else c.tags + t) else c.tags.filterNot { tagLabel(it).equals(tagLabel(t), ignoreCase = true) }
        if (tags2 != c.tags) ClipStore.updateClip(x.first.file, c.copy(tags = tags2))
    }
    BoxSheet(if (chosen.size == 1) "Tag 1 clip" else "Tag ${chosen.size} clips", "A tap puts it on all of them, or takes it off all", onClose = onDone,
        main = BoxKey("Done", Icons.Outlined.Check) {
            // a tag typed and not added yet goes on them too
            if (adding && typed.isNotBlank()) withNewTag(order, typed)?.let { (_, t) -> set(t, true) }
            onDone()
        }) {
        TagGroup(order, state = { t -> when (tagOn(now, t)) { true -> ToggleableState.On; null -> ToggleableState.Indeterminate; false -> ToggleableState.Off } },
            onTap = { t -> set(t, tagOn(now, t) != true) }, typed = typed, onTyped = { typed = it }, adding = adding, onAdding = { adding = it },
            onAdd = { s -> withNewTag(order, s)?.let { (o, t) -> order = o; set(t, true) }; typed = ""; adding = false })
    }
}
