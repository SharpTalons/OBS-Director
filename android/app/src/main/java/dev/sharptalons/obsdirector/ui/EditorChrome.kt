package dev.sharptalons.obsdirector.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The parts the editors are built from, top to bottom: the top bar (56 dp, which Edit audio shares), and Clip Studio's
 * transport (52 dp), tool row (64 dp) and tabs (60 dp). Every touch target is 44 dp or more, every icon has a name for
 * TalkBack, and long text ends in "…" instead of running into its neighbour, also at the largest font size (the bars then grow
 * taller than their usual height instead of overlapping).
 */

/** Closes the ⋮ menu of [EditorTop]; [EditorMenuItem] calls it after its action. */
val LocalEditorMenuClose = compositionLocalOf<() -> Unit> { {} }

/** One line of the ⋮ menu: it does [onClick], then the menu closes. */
@Composable
fun EditorMenuItem(label: String, icon: ImageVector? = null, onClick: () -> Unit) {
    val close = LocalEditorMenuClose.current
    DropdownMenuItem(text = { Text(label, style = Type.body, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        leadingIcon = icon?.let { { Icon(it, null, tint = T.text2) } },
        onClick = { close(); onClick() })
}

/** A round 44 dp icon button with the name [name] for screen readers. */
@Composable
fun EditorIconButton(icon: ImageVector, name: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = name }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = if (enabled) T.text else T.muted.copy(alpha = 0.45f))
    }
}

/**
 * The top bar: Close, [small] (one line) over [title] (one line), the ⋮ menu if [menu] is given (its items are
 * [EditorMenuItem]s), and one filled button [action] (Export, Save; "" none). [extra]: keys before them. At least 56 dp tall.
 */
@Composable
fun EditorTop(small: String, title: String, onClose: () -> Unit, action: String, actionEnabled: Boolean, onAction: () -> Unit,
              menu: (@Composable () -> Unit)? = null, extra: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = "Close" },
            contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Close, null, tint = T.text) }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp).semantics(mergeDescendants = true) { heading() }) {
            // as both designs have it: the small line over the title
            if (small.isNotBlank()) Text(small, style = Type.small.copy(color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(title, style = Type.body.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        extra()
        if (menu != null) {
            var open by remember { mutableStateOf(false) }
            Box {
                EditorIconButton(Icons.Outlined.MoreVert, "More") { open = true }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = T.surfaceHigh) {
                    CompositionLocalProvider(LocalEditorMenuClose provides { open = false }) { menu() }
                }
            }
        }
        if (action.isNotEmpty()) Box(Modifier.heightIn(min = 44.dp).widthIn(min = 64.dp, max = 132.dp).clip(RoundedCornerShape(22.dp))
            .background(if (actionEnabled) T.primary else T.raised)
            .clickable(enabled = actionEnabled, role = Role.Button, onClick = onAction).padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center) {
            Text(action, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = if (actionEnabled) T.onPrimary else T.muted),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** "0:12.4": minutes, seconds and tenths. */
fun editorClock(ms: Long): String {
    val t = ms.coerceAtLeast(0)
    return "%d:%02d.%d".format(t / 60_000, t / 1000 % 60, t / 100 % 10)
}

/** "2:00" (or "1:02:00"): a length to the second. */
fun editorLength(ms: Long): String {
    val s = (ms.coerceAtLeast(0) + 500) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** The transport's left side as the plan has it: "0:12.4 / 2:00", the digits all the same width. */
@Composable
fun EditorTime(positionMs: Long, totalMs: Long) {
    val text: AnnotatedString = buildAnnotatedString {
        withStyle(SpanStyle(color = T.text, fontWeight = FontWeight.Medium)) { append(editorClock(positionMs)) }
        withStyle(SpanStyle(color = T.muted)) { append(" / ${editorLength(totalMs)}") }
    }
    Text(text, style = Type.mono.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/**
 * The transport (52 dp): [left] (the time), a 52 dp round Play or Pause button exactly in the middle of the screen whatever is
 * left and right of it, and [right] (undo, redo, full screen). [near] puts one control on each side of Play (Back 5 s, On 5 s),
 * each in a 44 dp square. Each side gets only the room it has: its content must be able to shrink or end in "…".
 */
@Composable
fun EditorTransport(left: @Composable () -> Unit, playing: Boolean, enabled: Boolean, onPlay: () -> Unit, right: @Composable () -> Unit,
                    near: Pair<@Composable () -> Unit, @Composable () -> Unit>? = null) {
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        // half the width less half of Play, a gap, and the near controls
        val side = maxWidth / 2 - 26.dp - 8.dp - (if (near != null) 52.dp else 0.dp)
        Box(Modifier.align(Alignment.CenterStart).padding(start = 12.dp).widthIn(max = side - 12.dp)) { left() }
        Row(Modifier.align(Alignment.CenterEnd).padding(end = 4.dp).widthIn(max = side - 4.dp), verticalAlignment = Alignment.CenterVertically) { right() }
        Box(Modifier.align(Alignment.Center).size(52.dp).clip(CircleShape).background(if (enabled) T.primary else T.raised)
            .clickable(enabled = enabled, role = Role.Button, onClick = onPlay)
            .semantics { contentDescription = if (playing) "Pause" else "Play" }, contentAlignment = Alignment.Center) {
            Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, tint = if (enabled) T.onPrimary else T.muted, modifier = Modifier.size(28.dp))
        }
        if (near != null) {
            Box(Modifier.align(Alignment.Center).offset(x = (-52).dp).size(44.dp), contentAlignment = Alignment.Center) { near.first() }
            Box(Modifier.align(Alignment.Center).offset(x = 52.dp).size(44.dp), contentAlignment = Alignment.Center) { near.second() }
        }
    }
}

/** With true, the keys of a [ToolRow] share its width (none scrolls off) instead of being 64 dp or more each. */
private val LocalToolFit = compositionLocalOf { false }

/**
 * The tool row (64 dp or more): [ToolKey]s side by side, 4 dp apart and all as tall as the tallest, scrolling sideways when they don't fit. With [fit] they share the width and nothing
 * scrolls, each at least 44 dp (for a few keys that have to be seen together, like Edit audio's six nudges at 360 dp).
 */
@Composable
fun ToolRow(fit: Boolean = false, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).then(if (fit) Modifier else Modifier.horizontalScroll(rememberScrollState()))
        .padding(horizontal = if (fit) 4.dp else 8.dp, vertical = 4.dp).height(IntrinsicSize.Max),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        CompositionLocalProvider(LocalToolFit provides fit) { content() }
    }
}

/**
 * A key of the [ToolRow]: [icon] over its [label] (a label of several words may take two lines, three with large text; a single
 * word too long ends in "…"; the whole label is its name for TalkBack), 56 dp tall, taller for a second line, and at least 64 dp wide. [main]: the tinted key of what this category adds. [on]: a toggle that is on.
 * [negative]: the colour of Delete. Call it inside [ToolRow].
 */
@Composable
fun RowScope.ToolKey(label: String, icon: ImageVector, main: Boolean = false, on: Boolean = false, negative: Boolean = false,
                     enabled: Boolean = true, state: String? = null, onClick: () -> Unit) {
    val fit = LocalToolFit.current
    // with big text a key is wider, so a long word ("recording") isn't broken in the middle
    val most = if (bigText()) 160.dp else 96.dp
    KeyBody(label, icon, main, on, negative, enabled, onClick,
        (if (fit) Modifier.weight(1f).widthIn(min = 44.dp) else Modifier.widthIn(min = 64.dp, max = most)).align(Alignment.Top)
            .fillMaxHeight().then(if (state == null) Modifier else Modifier.semantics { stateDescription = state }))
}

/**
 * A [ToolKey] with short text in place of the icon ([glyph]: "−1", "+0.1", a time) over its [label], for keys a number says
 * better than a drawing (Edit audio's nudges). [name] is what TalkBack says instead of the two lines ("Move the start 1 second earlier").
 */
@Composable
fun RowScope.ToolKey(label: String, glyph: String, name: String, main: Boolean = false, on: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val fit = LocalToolFit.current
    KeyBody(label, null, main, on, false, enabled, onClick,
        (if (fit) Modifier.weight(1f).widthIn(min = 44.dp) else Modifier.widthIn(min = 64.dp, max = 96.dp)).align(Alignment.Top).fillMaxHeight().semantics { contentDescription = name }, glyph)
}

/** The key that lets go of what is chosen (a chevron down): the first key of the row while something is chosen. */
@Composable
fun RowScope.ToolDone(onClick: () -> Unit) = ToolKey("Done", Icons.Outlined.ExpandMore, onClick = onClick)

@Composable
private fun KeyBody(label: String, icon: ImageVector?, main: Boolean, on: Boolean, negative: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier,
                    glyph: String = "") {
    val ink: Color = when {
        !enabled -> T.muted.copy(alpha = 0.45f)
        negative -> T.negative
        on -> T.onSecondaryContainer
        main -> T.onPrimary
        else -> T.text
    }
    // the main key is filled like the top bar's button, as the designs have it
    val fill = when { on -> T.secondaryContainer; main && enabled -> T.primary; main -> T.raised; else -> Color.Transparent }
    val words = Type.tiny.copy(color = ink, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    // where a one-line key would be centred, so a label on two lines keeps its icon level with the neighbours'
    val oneLine = rememberTextMeasurer().measure("A", words).size.height
    val top = with(LocalDensity.current) { ((56.dp - (if (icon != null) 24.dp else 24.sp.toDp()) - oneLine.toDp()) / 2).coerceAtLeast(0.dp) }
    Column(modifier.heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).background(fill)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics(mergeDescendants = true) { if (on) selected = true }.padding(horizontal = 4.dp, vertical = top),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (icon != null) Icon(icon, null, tint = ink, modifier = Modifier.size(24.dp))
        // a long glyph (a time with hours) a little smaller, so it fits the 60 dp of six keys at 360 dp
        else Text(glyph, style = Type.body.copy(color = ink, fontSize = if (glyph.length > 5) 14.sp else 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold,
            fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false, overflow = TextOverflow.Clip, textAlign = TextAlign.Center)
        // as wide as the label needs (up to the key's own limit), so a row shows as many keys as fit
        Text(label, style = words, maxLines = if (' ' !in label) 1 else if (bigText()) 3 else 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A slider in place of the tool row (64 dp or more): a Done key, [label] and its value [text] over the slider. [onChange] gets every
 * value as it is dragged (so the sound can change with it), [onChangeFinished] the end of a drag, [onDone] the Done key.
 */
@Composable
fun ToolSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, text: String, onChange: (Float) -> Unit, onDone: () -> Unit,
               onChangeFinished: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        KeyBody("Done", Icons.Outlined.ExpandMore, main = false, on = false, negative = false, enabled = true, onClick = onDone, modifier = Modifier.width(64.dp))
        Column(Modifier.weight(1f).padding(start = 8.dp, end = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = Type.small.copy(color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(text, style = Type.mono.copy(fontSize = 13.sp), maxLines = 1, modifier = Modifier.padding(start = 8.dp))
            }
            Slider(value = value.coerceIn(range), onValueChange = onChange, valueRange = range, onValueChangeFinished = onChangeFinished,
                colors = SliderDefaults.colors(thumbColor = T.primary, activeTrackColor = T.primary, inactiveTrackColor = T.raised),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label; stateDescription = text })
        }
    }
}

/** One tab: [id] is what [EditorTabs] reports, [sub] an optional second line (Edit audio's Start and End show their time). */
data class EditorTab(val id: String, val label: String, val icon: ImageVector, val sub: String = "")

/**
 * The tabs along the bottom (at least 60 dp): each an icon (in a 56×28 pill while it is the one on; the pill narrows where seven tabs
 * share 360 dp) over a one-line label, all the width shared equally, so every tab is seen without scrolling.
 */
@Composable
fun EditorTabs(tabs: List<EditorTab>, on: String, onTab: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(T.surface)) {
        val cell = maxWidth / tabs.size.coerceAtLeast(1)
        val pill = minOf(56.dp, cell - 4.dp)
        // the names grow with the text size only as far as a tab's width allows: one size for all, measured on the widest
        // name in bold, so none is cut (as the app's own tabs do)
        val measurer = rememberTextMeasurer()
        val small = Type.tiny
        val room = with(LocalDensity.current) { cell.roundToPx() - 2.dp.roundToPx() }
        val widest = tabs.maxOfOrNull { measurer.measure(it.label, small.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false).size.width } ?: 0
        val named = if (widest <= room) small else small.copy(fontSize = small.fontSize * (room.toFloat() / widest), lineHeight = small.lineHeight * (room.toFloat() / widest))
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).selectableGroup()) {
            for (tab in tabs) {
                val isOn = tab.id == on
                Column(Modifier.weight(1f).heightIn(min = 60.dp).clickable(role = Role.Tab) { onTab(tab.id) }
                    .semantics(mergeDescendants = true) { selected = isOn }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Box(Modifier.size(pill, 28.dp).clip(RoundedCornerShape(14.dp)).background(if (isOn) T.secondaryContainer else Color.Transparent),
                        contentAlignment = Alignment.Center) {
                        Icon(tab.icon, null, tint = if (isOn) T.onSecondaryContainer else T.text2, modifier = Modifier.size(22.dp))
                    }
                    Text(tab.label, style = named.copy(color = if (isOn) T.text else T.text2, fontWeight = if (isOn) FontWeight.SemiBold else FontWeight.Medium),
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 2.dp))
                    if (tab.sub.isNotBlank()) Text(tab.sub, style = Type.tiny.copy(color = T.muted, fontSize = atLeast(10f)), maxLines = 1, softWrap = false,
                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}
