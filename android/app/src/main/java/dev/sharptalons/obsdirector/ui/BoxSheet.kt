package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/*
 * Every small box of the phone app is this one bottom sheet (0.30): a head (title, one line under it, ✕), what the box
 * holds, scrolling inside it when the keyboard or large text leaves too little room, then one bright main key across the
 * width and a second one as a text key under it. It rises and drops like the other sheets; Back closes it.
 */

/** A key of a [BoxSheet]. [progress] 0..1 turns the main key into a progress bar with [label] on it (an update downloading). */
internal class BoxKey(val label: String, val icon: ImageVector? = null, val enabled: Boolean = true, val progress: Float? = null,
                      val name: String? = null, val onClick: () -> Unit)

/**
 * The one sheet. [onClose] runs once it has dropped (✕, Back, a tap outside or a swipe down). With [closable] false
 * (an update downloading) it stays until its work is done, as today's box did. [head] adds keys to the head before ✕
 * (Edit note's play and Save); [foot] adds a line under the keys (the note's "Next clip without a note").
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BoxSheet(title: String, sub: String?, onClose: () -> Unit, main: BoxKey? = null, second: BoxKey? = null,
                      closable: Boolean = true, closeName: String = "Close", head: (@Composable () -> Unit)? = null,
                      foot: (@Composable () -> Unit)? = null, onCloseAsk: (() -> Unit)? = null, closeAtStart: Boolean = false,
                      content: @Composable ColumnScope.() -> Unit) {
    val canClose by rememberUpdatedState(closable)
    val close by rememberUpdatedState(onClose)
    // with [onCloseAsk] (changes not saved) every way of closing asks first instead: ✕, Back, a tap outside, a swipe down
    val ask by rememberUpdatedState(onCloseAsk)
    val scope = rememberCoroutineScope()
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { v ->
        when {
            v != SheetValue.Hidden -> true
            !canClose -> false
            ask != null -> { scope.launch { ask?.invoke() }; false }
            else -> true
        }
    })
    // ✕ drops the sheet as a swipe would, then says it closed
    val drop: () -> Unit = { ask?.invoke() ?: run { if (canClose) scope.launch { state.hide() }.invokeOnCompletion { close() } } }
    ModalBottomSheet(onDismissRequest = { if (canClose) close() }, sheetState = state, containerColor = T.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), properties = ModalBottomSheetProperties(shouldDismissOnBackPress = closable),
        contentWindowInsets = { WindowInsets(0) },
        // no handle, as in the design: the sheet still drops with a swipe down, ✕ or Back
        dragHandle = null) {
        BoxBody(title, sub, drop, main, second, closable, closeName, head, foot, closeAtStart, content)
    }
}

@Composable
private fun BoxBody(title: String, sub: String?, onClose: () -> Unit, main: BoxKey?, second: BoxKey?, closable: Boolean, closeName: String,
                    head: (@Composable () -> Unit)?, foot: (@Composable () -> Unit)?, closeAtStart: Boolean, content: @Composable ColumnScope.() -> Unit) {
    // the keyboard and the gesture bar take their room from the sheet, so the main key always shows above them
    Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom))
        .semantics { paneTitle = title }) {
        val big = bigText()
        val x = @Composable {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = closeName },
                contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Close, null, tint = T.text2) }
        }
        Row(Modifier.fillMaxWidth().padding(start = if (closeAtStart && closable) 8.dp else 24.dp, end = 12.dp, top = 16.dp), verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (closeAtStart && closable) x()
            Column(Modifier.weight(1f).padding(top = 8.dp).semantics(mergeDescendants = true) { heading() }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = Type.body.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold))
                if (!sub.isNullOrEmpty()) Text(sub, style = Type.body.copy(fontSize = 14.sp, lineHeight = 20.sp, color = T.text2))
            }
            // with large text the head's own keys go under the title, so the title keeps its width
            if (!big) head?.invoke()
            if (closable && !closeAtStart) x()
        }
        if (big && head != null) Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) { head() }
        // what the box holds scrolls inside it; the keys stay put under it
        // the last line never sits on the sheet's edge: 24 dp under it (plus the gesture bar), also when it scrolls
        val keys = main != null || second != null || foot != null
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = if (keys) 4.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
        if (keys) Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 10.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            main?.let { BoxMainKey(it) }
            second?.let { BoxTextKey(it) }
            foot?.invoke()
        }
    }
}

/** The box's bright main key: full width, 56 dp; with [BoxKey.progress] a bar fills it from the left and it can't be pressed. */
@Composable
internal fun BoxMainKey(k: BoxKey) {
    val on = k.enabled && k.progress == null
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(28.dp)).background(if (on) T.primary else T.raised)
        .drawBehind { k.progress?.let { p -> drawRect(T.primaryContainer, size = size.copy(width = size.width * p.coerceIn(0f, 1f))) } }
        .clickable(enabled = on, role = Role.Button, onClick = k.onClick)
        .semantics { k.name?.let { contentDescription = it }; if (k.progress != null) { liveRegion = LiveRegionMode.Polite; stateDescription = k.label } }
        .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        val ink = when { on -> T.onPrimary; k.progress != null -> T.onPrimaryContainer; else -> T.muted }
        if (k.icon != null) Icon(k.icon, null, tint = ink, modifier = Modifier.size(22.dp))
        Text(k.label, style = Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = ink), textAlign = TextAlign.Center)
    }
}

/** The second key: words only, in the primary colour, 48 dp to touch. */
@Composable
internal fun BoxTextKey(k: BoxKey, modifier: Modifier = Modifier, wide: Boolean = true) {
    Text(k.label, style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (k.enabled) T.primary else T.muted), textAlign = TextAlign.Center,
        modifier = modifier.then(if (wide) Modifier.fillMaxWidth() else Modifier).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(enabled = k.enabled, role = Role.Button, onClick = k.onClick)
            .semantics { k.name?.let { contentDescription = it } }.padding(horizontal = 12.dp).wrapContentHeight())
}

/** A red line of words, read out when it appears and scrolled into sight: what went wrong, in plain words. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun BoxError(text: String, center: Boolean = false) {
    val seen = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    androidx.compose.runtime.LaunchedEffect(text) { runCatching { seen.bringIntoView() } }
    Text(text, style = Type.body.copy(color = T.negative, fontWeight = FontWeight.Medium), textAlign = if (center) TextAlign.Center else null,
        modifier = Modifier.then(if (center) Modifier.fillMaxWidth() else Modifier).bringIntoViewRequester(seen).semantics { liveRegion = LiveRegionMode.Polite })
}

/** A small grey label over a group of choices ("When"). */
@Composable
internal fun BoxLabel(text: String) {
    Text(text, style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = T.text2), modifier = Modifier.semantics { heading() })
}

/** Two or three choice cards side by side: a title and a line each; the chosen one has a blue edge and a faint blue fill. */
@Composable
internal fun ChoiceCards(label: String, options: List<Triple<String, String, String>>, current: String, onPick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BoxLabel(label)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            options.forEach { (id, title, line) ->
                val on = id == current
                Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(if (on) T.primaryContainer.copy(alpha = 0.45f) else T.surface2)
                    .then(if (on) Modifier.border(2.dp, T.primary, RoundedCornerShape(18.dp)) else Modifier)
                    .clickable(role = Role.RadioButton) { onPick(id) }.semantics(mergeDescendants = true) { selected = on }.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = T.text))
                    Text(line, style = Type.body.copy(fontSize = 13.sp, lineHeight = 18.sp, color = T.text2))
                }
            }
        }
    }
}

/** One choice of a list of radio rows: a ring, its name and a line, and a figure at the end; [why] replaces the line when it can't be chosen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RadioRow(title: String, line: String, end: String, on: Boolean, enabled: Boolean = true, why: String? = null, mark: String? = null, onPick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(16.dp)).clickable(enabled = enabled, role = Role.RadioButton, onClick = onPick)
        .semantics(mergeDescendants = true) { selected = on; if (!enabled) disabled() }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(24.dp).clip(CircleShape).border(if (on) 7.dp else 2.dp, if (!enabled) T.control else if (on) T.primary else T.outline, CircleShape))
        Column(Modifier.weight(1f)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(title, style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (enabled) T.text else T.muted))
                if (mark != null) Text(mark, style = Type.small.copy(fontWeight = FontWeight.SemiBold, color = T.onPrimaryContainer),
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(T.primaryContainer).padding(horizontal = 8.dp, vertical = 2.dp))
            }
            Text(why ?: line, style = Type.body.copy(fontSize = 13.sp, lineHeight = 18.sp, color = if (why != null) T.warning else T.text2))
        }
        Text(end, style = Type.figure.copy(fontWeight = FontWeight.SemiBold, color = if (enabled) T.text else T.muted))
    }
}

/** The clip a box is about: its first frame if a video of it is on the phone, else a plain sound tile; its name and "Clip 2 · 37:28". */
@Composable
internal fun ClipCard(title: String, line: String, frame: ImageBitmap? = null) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(104.dp, 66.dp).clip(RoundedCornerShape(14.dp)).background(T.primaryContainer), contentAlignment = Alignment.Center) {
            if (frame != null) androidx.compose.foundation.Image(frame, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            else Icon(Icons.Outlined.GraphicEq, null, tint = T.onPrimaryContainer, modifier = Modifier.size(30.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold))
            Text(line, style = Type.body.copy(color = T.text2))
        }
    }
}

/** Whether the phone asks for less movement (Remove animations): moving drawings then stand still. */
@Composable
internal fun reduceMotion(): Boolean {
    val context = LocalContext.current
    return remember { runCatching { android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f) == 0f }
}

/** Shakes once sideways when [times] goes up (a wrong PIN); still when the phone asks for less movement. */
@Composable
internal fun Modifier.shakeOn(times: Int): Modifier {
    val x = remember { Animatable(0f) }
    val still = reduceMotion()
    androidx.compose.runtime.LaunchedEffect(times) {
        if (times == 0 || still) return@LaunchedEffect
        for (d in listOf(14f, -12f, 9f, -6f, 3f, 0f)) x.animateTo(d, tween(45))
    }
    return this.offset { IntOffset(x.value.dp.roundToPx(), 0) }
}
