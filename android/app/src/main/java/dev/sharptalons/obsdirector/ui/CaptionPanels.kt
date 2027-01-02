package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.CaptionColours
import dev.sharptalons.obsdirector.core.CaptionLine
import dev.sharptalons.obsdirector.core.CaptionLook
import dev.sharptalons.obsdirector.core.CaptionStyle
import dev.sharptalons.obsdirector.core.CaptionVideo
import dev.sharptalons.obsdirector.core.CaptionWord
import dev.sharptalons.obsdirector.core.Languages
import dev.sharptalons.obsdirector.core.Layers
import dev.sharptalons.obsdirector.core.StudioEditor
import kotlin.math.roundToInt

/** The two things the Captions tab opens under the picture, where the timeline was, so every choice shows at once. */
internal enum class CaptionPanel { LOOK, COLOURS }

/** The words the small pictures show, "first" the one being said. */
internal val SAMPLE = CaptionLine("sample", 0, 3500, "If this is your first time here,".split(' ').mapIndexed { i, w -> CaptionWord(w, i * 500L, (i + 1) * 500L) })
internal const val SAMPLE_AT = 2200L

@Composable
internal fun CaptionPanelView(which: CaptionPanel, ed: StudioEditor, still: ImageBitmap?, ratio: Float, onDone: () -> Unit, modifier: Modifier = Modifier, lang: String = "") {
    Column(modifier.fillMaxWidth().background(T.surface)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text((if (which == CaptionPanel.LOOK) "Look" else "Colours") + if (lang.isEmpty()) "" else " · ${Languages.name(lang)}", style = Type.cardTitle.copy(fontSize = 18.sp), modifier = Modifier.weight(1f).semantics { heading() })
            Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onDone).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.ExpandMore, null, tint = T.primary)
                Text("Done", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(start = 4.dp))
            }
        }
        // the warning sits above what scrolls; its place is kept while there is nothing to say, so nothing moves
        if (which == CaptionPanel.COLOURS) {
            val hard = Layers.styleOf(ed.project, lang).hardToRead
            Text(HARD_TO_READ, style = Type.meta.copy(color = Tints.amber.ink), modifier = Modifier.padding(horizontal = 16.dp)
                .then(if (hard) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier.alpha(0f).clearAndSetSemantics { }))
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (which == CaptionPanel.LOOK) Looks(ed, still, ratio, lang) else Colours(ed, lang)
        }
    }
}

/** The ten looks side by side, each a small picture of the project's own frame with a sample on it. */
@Composable
private fun Looks(ed: StudioEditor, still: ImageBitmap?, ratio: Float, lang: String) {
    val style = Layers.styleOf(ed.project, lang)
    val width = if (ratio >= 1f) 168.dp else (168.dp * ratio).coerceAtLeast(96.dp)
    val height = width / ratio
    val big = bigText()
    val row = rememberLazyListState(initialFirstVisibleItemIndex = CaptionLook.entries.indexOf(style.preset).coerceAtLeast(1) - 1)
    LazyRow(Modifier.fillMaxWidth(), row, horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp)) {
        itemsIndexed(CaptionLook.entries, key = { _, l -> l.id }) { _, look ->
            val on = style.preset == look
            // with large text the cell is wide enough for the longest name: none breaks inside a word
            Column(Modifier.width(if (big) maxOf(width, 168.dp) else width).selectable(on, role = Role.RadioButton) { ed.style(lang) { copy(look = look.id) } }
                .semantics(mergeDescendants = true) { contentDescription = look.label }, horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.size(width, height).clip(RoundedCornerShape(12.dp)).background(Color(0xFF2E3F78))
                    .then(if (on) Modifier.border(3.dp, T.primary, RoundedCornerShape(12.dp)) else Modifier)) {
                    if (still != null) {
                        // cut to the frame from its middle, as the picture is filled
                        val s = maxOf(size.width / still.width, size.height / still.height)
                        val cut = IntSize((size.width / s).toInt().coerceAtLeast(1), (size.height / s).toInt().coerceAtLeast(1))
                        drawImage(still, IntOffset((still.width - cut.width) / 2, (still.height - cut.height) / 2), cut, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
                    } else {
                        drawCircle(Color(0xFF465790), size.minDimension * 0.45f, Offset(size.width / 2, size.height * 0.2f))
                        drawCircle(Color(0xFF8A5A3C), size.minDimension * 0.12f, Offset(size.width / 2, size.height * 0.42f))
                    }
                    drawIntoCanvas { CaptionVideo.draw(it.nativeCanvas, size.width.toInt(), size.height.toInt(), SAMPLE, SAMPLE_AT, style.copy(look = look.id)) }
                }
                Text(look.label, style = Type.body.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = if (on) T.primary else T.text),
                    textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 6.dp))
            }
        }
    }
    if (style.preset.canLight) Box(Modifier.padding(horizontal = 16.dp)) {
        ToggleRow("Light up each word", "The word being said is coloured", style.lit) { on -> ed.style(lang) { copy(lit = on) } }
    }
}

/** The parts of a caption that have a colour of their own. */
internal enum class CaptionPart(val label: String) {
    TEXT("Text"), BACK("Background"), SPOKEN("Spoken word"), EDGE("Edge");

    fun of(s: CaptionStyle): Int? = when (this) { TEXT -> s.text; BACK -> s.back; SPOKEN -> s.spoken; EDGE -> s.edge }
    fun set(s: CaptionStyle, c: Int): CaptionStyle = when (this) {
        TEXT -> s.copy(textColour = c); BACK -> s.copy(backColour = c, noBack = false); SPOKEN -> s.copy(spokenColour = c); EDGE -> s.copy(edgeColour = c)
    }

    companion object {
        /** the ones [s]'s look uses */
        fun used(s: CaptionStyle): List<CaptionPart> = entries.filter { it == TEXT || it == BACK || it == SPOKEN && s.showsSpoken || it == EDGE && s.preset.edge != null }
    }
}

internal const val HARD_TO_READ = "These colours are hard to read together."

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun Colours(ed: StudioEditor, lang: String) {
    val style = Layers.styleOf(ed.project, lang)
    var own by remember { mutableStateOf<CaptionPart?>(null) }
    for (part in CaptionPart.used(style)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.padding(horizontal = 16.dp)) { Lab(part.label) }
            val now = part.of(style)
            // wrapped, so every choice is in sight
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.Center) {
                // the look's own colour, where it isn't one of the ready ones
                val look = part.of(CaptionStyle(look = style.look))
                if (look != null && CaptionColours.READY.none { it.first == look })
                    Swatch(look, "${part.label}, the look's own colour", now == look) { ed.style(lang) { part.set(this, look) } }
                if (part == CaptionPart.BACK) Chip("None", now == null, "${part.label}, none") { ed.style(lang) { copy(noBack = true) } }
                CaptionColours.READY.forEach { (colour, name) ->
                    Swatch(colour, "${part.label}, ${name.lowercase()}", now == colour) { ed.style(lang) { part.set(this, colour) } }
                }
                val mine = now != null && now != look && CaptionColours.READY.none { it.first == now }
                Chip("Your own colour", mine || own == part, "${part.label}, your own colour") { own = if (own == part) null else part }
            }
            if (own == part) OwnColour(ed, part, lang)
            if (part == CaptionPart.BACK && now != null) SeeThrough(ed, lang)
        }
    }
    Box(Modifier.padding(horizontal = 16.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
        .clickable(enabled = !style.ownColoursOnly, role = Role.Button) { own = null; ed.style(lang) { ownColours() } }, contentAlignment = Alignment.CenterStart) {
        Text("Back to the look's own colours", style = Type.body.copy(color = if (style.ownColoursOnly) T.muted else T.primary, fontWeight = FontWeight.SemiBold))
    }
}

@Composable
private fun Swatch(colour: Int, name: String, on: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).selectable(on, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = name },
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(Color(colour)).border(if (on) 3.dp else 1.dp, if (on) T.primary else T.outline, CircleShape),
            contentAlignment = Alignment.Center) { if (on) Icon(Icons.Outlined.Check, null, tint = Color(CaptionColours.on(colour)), modifier = Modifier.size(20.dp)) }
    }
}

@Composable
private fun Chip(label: String, on: Boolean, name: String, onClick: () -> Unit) {
    Box(Modifier.padding(horizontal = 4.dp).heightIn(min = 48.dp).widthIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
        .background(if (on) T.secondaryContainer else T.surface2).selectable(on, role = Role.RadioButton, onClick = onClick)
        .semantics { contentDescription = name }.padding(horizontal = 14.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(label, style = Type.body.copy(fontWeight = FontWeight.Medium, color = if (on) T.onSecondaryContainer else T.text))
    }
}

/** A colour of the person's own: its hue, how light, and its number. A slide is one step to undo. */
@Composable
private fun OwnColour(ed: StudioEditor, part: CaptionPart, lang: String) {
    val start = part.of(Layers.styleOf(ed.project, lang)) ?: CaptionColours.BLACK
    var hue by remember(part) { mutableFloatStateOf(CaptionColours.hueAndLight(start).first) }
    var light by remember(part) { mutableFloatStateOf(CaptionColours.hueAndLight(start).second) }
    var hex by remember(part) { mutableStateOf(CaptionColours.hex(start)) }
    fun slid() {
        val c = CaptionColours.of(hue, light)
        hex = CaptionColours.hex(c)
        ed.dragStyle(lang) { part.set(this, c) }
    }
    Column(Modifier.padding(horizontal = 16.dp)) {
        for ((name, isHue) in listOf("Colour" to true, "Light and dark" to false)) {
            Text(name, style = Type.meta.copy(color = T.text2))
            Slider(if (isHue) hue else light, { if (isHue) hue = it else light = it; slid() }, onValueChangeFinished = { ed.commit() },
                valueRange = if (isHue) 0f..360f else 0f..1f,
                colors = SliderDefaults.colors(thumbColor = T.primary, activeTrackColor = T.primary, inactiveTrackColor = T.raised),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "${part.label}, ${name.lowercase()}" })
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(Color(part.of(Layers.styleOf(ed.project, lang)) ?: start)).border(1.dp, T.outline, CircleShape))
            Text("#", style = Type.bodyLarge.copy(color = T.text2))
            BasicTextField(hex, { typed ->
                hex = typed.removePrefix("#").take(6)
                CaptionColours.fromHex(hex)?.let { c ->
                    hue = CaptionColours.hueAndLight(c).first; light = CaptionColours.hueAndLight(c).second
                    ed.style(lang) { part.set(this, c) }
                }
            }, singleLine = true, textStyle = Type.bodyLarge.copy(color = T.text), cursorBrush = SolidColor(T.primary),
                modifier = Modifier.widthIn(min = 120.dp).weight(1f).semantics { contentDescription = "${part.label}: hex colour, six letters" },
                decorationBox = { field -> Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(T.sunken).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) { field() } })
        }
    }
}

@Composable
private fun SeeThrough(ed: StudioEditor, lang: String) {
    val clear = Layers.styleOf(ed.project, lang).clear
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row {
            Text("See-through", style = Type.meta.copy(color = T.text2), modifier = Modifier.weight(1f))
            Text("$clear%", style = Type.meta.copy(color = T.text2, fontFeatureSettings = "tnum"))
        }
        Slider(clear.toFloat(), { v -> ed.dragStyle(lang) { copy(seeThrough = v.roundToInt()) } }, onValueChangeFinished = { ed.commit() }, valueRange = 0f..100f,
            colors = SliderDefaults.colors(thumbColor = T.primary, activeTrackColor = T.primary, inactiveTrackColor = T.raised),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "See-through"; stateDescription = "$clear%" })
    }
}
