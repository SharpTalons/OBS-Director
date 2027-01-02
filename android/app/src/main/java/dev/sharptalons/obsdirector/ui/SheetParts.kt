package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The approved mock-ups' sheet parts, one to one with their CSS: .sheet, .grab, .h2, .lab, .seg,
 * .main, .opt, .layer, .field and .tg/.sw. Every sheet in Clip Studio and on the session page is
 * built from these, so they look the same everywhere.
 */

/** For the screenshot tests only: sheets draw inside the screen, as in the mock-ups, instead of in a window of their own. */
internal object SheetsInline { @androidx.annotation.VisibleForTesting var on = false }

/** .sheet: the surface colour, 28 dp top corners, a 32 by 4 handle, 20 dp sides, 14 dp between parts. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MockSheet(onDismiss: () -> Unit, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    if (SheetsInline.on) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(T.surface)) {
                Box(Modifier.padding(top = 14.dp, bottom = 6.dp).size(32.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(T.control).align(Alignment.CenterHorizontally))
                Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
            }
        }
        return
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = T.surface, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { Box(Modifier.padding(top = 14.dp, bottom = 6.dp).size(32.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(T.control)) }) {
        // a sheet is a window of its own: messages are said over it
        Box {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp).let { if (scroll) it.verticalScroll(rememberScrollState()) else it },
                verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
            Messages(Modifier.align(Alignment.TopCenter))
        }
    }
}

/** .h2, with an optional .sub2 line under it. */
@Composable
internal fun SheetTitle(title: String, sub: String? = null) {
    Column(Modifier.semantics(mergeDescendants = true) { heading() }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = Type.body.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium))
        if (sub != null) Text(sub, style = Type.body.copy(fontSize = 14.sp, color = T.text2))
    }
}

/** .lab: a small grey label over a part. */
@Composable
internal fun Lab(text: String) {
    Text(text, style = Type.body.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = T.text2))
}

/** .seg: a sunken 20 dp track with a secondary pill on the chosen one. */
@Composable
internal fun Seg(options: List<Pair<String, String>>, current: String, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(T.sunken).padding(3.dp)) {
        options.forEach { (id, label) ->
            val on = id == current
            Box(Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(18.dp)).background(if (on) T.secondaryContainer else Color.Transparent)
                .clickable(role = Role.RadioButton) { onPick(id) }.semantics { selected = on }, contentAlignment = Alignment.Center) {
                Text(label, style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (on) T.onSecondaryContainer else T.text2),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp))
            }
        }
    }
}

/** .main: the sheet's one big blue button, 20 dp corners, 17 sp. */
@Composable
internal fun MainButton(text: String, icon: ImageVector?, height: Dp = 64.dp, enabled: Boolean = true, onClick: () -> Unit) {
    // (taller when big text needs two lines)
    Row(Modifier.fillMaxWidth().heightIn(min = height).clip(RoundedCornerShape(20.dp)).background(if (enabled) T.primary else T.raised)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        val ink = if (enabled) T.onPrimary else T.muted
        if (icon != null) Icon(icon, null, tint = ink, modifier = Modifier.size(24.dp))
        Text(text, style = Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = ink), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.weight(1f, fill = false))
    }
}

/** .opt: a choice card with a radio ring; the chosen one has a 2 dp blue edge and a faint blue fill. */
@Composable
internal fun OptCard(label: String, sub: String, on: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (on) T.chosenCard else T.surface2)
        .then(if (on) Modifier.border(2.dp, T.primary, RoundedCornerShape(18.dp)) else Modifier)
        .clickable(role = Role.RadioButton, onClick = onClick).semantics { selected = on }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(22.dp).clip(CircleShape).border(if (on) 7.dp else 2.dp, if (on) T.primary else T.outline, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(label, style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold))
            Text(sub, style = Type.body.copy(fontSize = 14.sp, color = T.text2))
        }
    }
}

/** .layer: one thing in a list in a sheet, with a 36 dp picture or icon box at its start. */
@Composable
internal fun LayerRow(lead: @Composable () -> Unit, title: String, sub: String, titleSize: Int = 14, faded: Boolean = false,
                      trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp)).background(T.surface2)
        .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) { lead() }
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.body.copy(fontSize = titleSize.sp, fontWeight = FontWeight.SemiBold, color = if (faded) T.muted else T.text),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) Text(sub, style = Type.body.copy(fontSize = atLeast(12f), color = T.text2))
        }
        trailing()
    }
}

/** A 36 dp icon box for [LayerRow]. */
@Composable
internal fun LayerIcon(icon: ImageVector, bg: Color, ink: Color) {
    Box(Modifier.size(36.dp).background(bg), contentAlignment = Alignment.Center) { Icon(icon, null, tint = ink, modifier = Modifier.size(20.dp)) }
}

/** .field: a 56 dp outlined box with 16 dp corners; its label sits above it as a [Lab]. */
@Composable
internal fun SheetField(value: String, onChange: (String) -> Unit, placeholder: String = "", sentences: Boolean = true) {
    OutlinedTextField(value, onChange, singleLine = true, shape = RoundedCornerShape(16.dp),
        placeholder = { if (placeholder.isNotEmpty()) Text(placeholder, style = Type.body.copy(fontSize = 16.sp, color = T.muted)) },
        textStyle = Type.body.copy(fontSize = 16.sp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = T.primary, unfocusedBorderColor = T.control, focusedTextColor = T.text, unfocusedTextColor = T.text, cursorColor = T.primary),
        keyboardOptions = KeyboardOptions(capitalization = if (sentences) KeyboardCapitalization.Sentences else KeyboardCapitalization.None),
        modifier = Modifier.fillMaxWidth())
}

/** .tg with .sw: a title and a line under it, with the mock-up's switch (no check in the knob). */
@Composable
internal fun ToggleRow(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Switch) { onChange(!on) }.semantics(mergeDescendants = true) { selected = on },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.body.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium))
            Text(sub, style = Type.body.copy(fontSize = atLeast(12f), color = T.text2))
        }
        Switch(on, null, colors = SwitchDefaults.colors(
            checkedThumbColor = T.onPrimary, checkedTrackColor = T.primary, checkedBorderColor = T.primary,
            uncheckedThumbColor = T.outline, uncheckedTrackColor = T.raised, uncheckedBorderColor = T.outline))
    }
}
