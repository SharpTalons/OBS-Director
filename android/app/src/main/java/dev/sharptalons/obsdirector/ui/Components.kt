package dev.sharptalons.obsdirector.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.Tag
import kotlinx.coroutines.launch

@Composable
fun DCard(modifier: Modifier = Modifier, padding: Dp = 18.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(T.surface)
            .padding(padding),
        content = content,
    )
}

@Composable
fun CardHeader(title: String, icon: ImageVector?, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, tint = T.muted, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(title, style = Type.cardTitle, modifier = Modifier.weight(1f))
        trailing()
    }
}

enum class PillKind { REC, WARN, OK, IDLE }

/**
 * A press source that plays the app's touch sound and tick. Material's own components draw their
 * ripple themselves rather than through [androidx.compose.foundation.LocalIndication], so they get
 * this to sound like every other tap in the app.
 */
@Composable
fun rememberTapSource(): MutableInteractionSource {
    val source = remember { MutableInteractionSource() }
    LaunchedEffect(source) {
        source.interactions.collect { if (it is PressInteraction.Release) dev.sharptalons.obsdirector.core.Feedback.tap() }
    }
    return source
}

/** Material You's switch colours: the primary track when on, an outlined dark track when off. */
@Composable
fun switchColors() = SwitchDefaults.colors(
    checkedThumbColor = T.onPrimary, checkedTrackColor = T.primary, checkedBorderColor = T.primary, checkedIconColor = T.primary,
    uncheckedThumbColor = T.outline, uncheckedTrackColor = T.raised, uncheckedBorderColor = T.outline,
)

/** Material You's check in the thumb of a switch that's on. */
@Composable
fun SwitchCheck(checked: Boolean) {
    if (checked) Icon(Icons.Outlined.Check, null, modifier = Modifier.size(SwitchDefaults.IconSize))
}

/** Material's switch in the app's colours, with a check in the thumb when on. With [label], the whole row toggles it. */
@Composable
fun DSwitch(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, label: String? = null) {
    val colors = switchColors()
    if (label == null) {
        Switch(checked, onChange, modifier.heightIn(min = 48.dp), colors = colors, thumbContent = { SwitchCheck(checked) }, interactionSource = rememberTapSource())
    } else {
        Row(
            modifier.heightIn(min = 48.dp)
                .toggleable(checked, interactionSource = rememberTapSource(), indication = androidx.compose.material3.ripple(), role = Role.Switch, onValueChange = onChange),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Switch(checked, null, colors = colors, thumbContent = { SwitchCheck(checked) })
            Spacer(Modifier.width(10.dp))
            Text(label, style = Type.body)
        }
    }
}

/** Material's filled button, in the primary blue. */
@Composable
fun PrimaryButton(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, enabled: Boolean = true, height: Dp = 48.dp, onClick: () -> Unit) {
    Button(
        onClick, modifier.heightIn(min = height.coerceAtLeast(48.dp)), enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = T.primary, contentColor = T.onPrimary, disabledContainerColor = T.raised, disabledContentColor = T.muted),
        contentPadding = PaddingValues(horizontal = 24.dp), interactionSource = rememberTapSource(),
    ) {
        if (icon != null) { Icon(icon, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = Type.body.copy(color = androidx.compose.ui.graphics.Color.Unspecified, fontWeight = FontWeight.Medium))
    }
}

/** Material's outlined button, with the app's line colour. */
@Composable
fun OutlineButton(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, enabled: Boolean = true, height: Dp = 48.dp, onClick: () -> Unit) {
    OutlinedButton(
        onClick, modifier.heightIn(min = height.coerceAtLeast(48.dp)), enabled = enabled,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = T.primary, disabledContentColor = T.muted),
        border = BorderStroke(1.dp, T.outline),
        contentPadding = PaddingValues(horizontal = 18.dp), interactionSource = rememberTapSource(),
    ) {
        if (icon != null) { Icon(icon, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = Type.body.copy(color = androidx.compose.ui.graphics.Color.Unspecified, fontWeight = FontWeight.Medium))
    }
}

/** Press and hold for [holdMs]; a red fill shows the progress. Releasing early cancels. */
@Composable
fun HoldButton(text: String, icon: ImageVector?, holdMs: Int, modifier: Modifier = Modifier, enabled: Boolean = true, neutral: Boolean = false, onDone: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val done by androidx.compose.runtime.rememberUpdatedState(onDone)
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .border(1.dp, T.control, CircleShape)
            .drawBehind { drawRect(if (neutral) T.control else T.negative, size = size.copy(width = size.width * progress.value)) }
            // TalkBack, Switch Access and a keyboard can't hold: for them it's a button whose double tap acts,
            // as HoldIconButton does; the hold is there to stop a stray thumb, not an announced choice
            .semantics {
                contentDescription = text
                role = Role.Button
                if (enabled) onClick(text) { done(); true }
            }
            .pointerInput(enabled, holdMs) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown()
                    var held = false
                    val job = scope.launch {
                        progress.snapTo(0f)
                        progress.animateTo(1f, tween(holdMs, easing = LinearEasing))
                        held = true
                        dev.sharptalons.obsdirector.core.Feedback.tap()
                        done()
                        progress.snapTo(0f)
                    }
                    // the hold ends with the finger: also when this gesture is torn down mid-hold (the key turned off as
                    // the connection dropped), so the action can never fire after the finger has gone
                    try {
                        val up = waitForUpOrCancellation()
                        // a tap, not a hold: say why nothing happened, instead of looking broken
                        if (!held && up != null) dev.sharptalons.obsdirector.core.Director.toast(holdMessage(text, holdMs))
                    } finally {
                        if (!held) job.cancel()
                        scope.launch { progress.animateTo(0f, tween(150)) }
                    }
                }
            }
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val c = if (!enabled) T.muted else if (progress.value > 0.05f && !neutral) Color.White else T.text
            if (icon != null) { Icon(icon, null, tint = c, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(8.dp)) }
            Text(text, style = Type.body.copy(color = c, fontWeight = FontWeight.Medium))
        }
    }
}

@Composable
fun SettingRow(label: String, modifier: Modifier = Modifier, value: @Composable () -> Unit) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = Type.body.copy(color = T.muted), modifier = Modifier.weight(1f).padding(end = 12.dp))
            value()
        }
        HorizontalDivider(color = T.rule)
    }
}

@Composable
fun Banner(kind: PillKind, icon: ImageVector, title: String, body: String, onDismiss: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    val (bg, ink) = when (kind) {
        PillKind.REC -> T.pillNegBg to T.negative
        PillKind.WARN -> T.pillWarnBg to T.warning
        PillKind.OK -> T.pillOkBg to T.pillOkInk
        PillKind.IDLE -> T.raised to T.text
    }
    // announced when it appears, so a new alert is heard without hunting for it
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(bg).semantics(mergeDescendants = false) { liveRegion = LiveRegionMode.Polite }.padding(14.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(icon, null, tint = ink, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(buildAnnotatedString {
                withStyle(SpanStyle(color = T.text, fontWeight = FontWeight.Medium)) { append(title) }
                append(" ")
                withStyle(SpanStyle(color = ink)) { append(body) }
            }, style = Type.body, modifier = Modifier.weight(1f))
            if (onDismiss != null) Box(Modifier.size(48.dp).offset(x = 12.dp, y = (-12).dp).clip(CircleShape).clickable(role = Role.Button, onClick = onDismiss)
                .semantics { contentDescription = "Dismiss" }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Close, null, tint = ink, modifier = Modifier.size(20.dp))
            }
        }
        Row(Modifier.padding(start = 30.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), content = actions)
    }
}


/**
 * A round icon button ([size], 48 dp unless bigger) that acts only when held for [holdMs]: the
 * button fills with [fill] as you hold, and letting go early does nothing. With a screen reader, a
 * double tap acts. [tint] colours the icon and [base] the button at rest.
 */
@Composable
fun HoldIconButton(icon: ImageVector, label: String, holdMs: Int, fill: Color, enabled: Boolean = true, size: Dp = 48.dp,
                   tint: Color = T.text, base: Color = T.raised, onDone: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val done by androidx.compose.runtime.rememberUpdatedState(onDone)
    Box(
        Modifier.size(size).clip(CircleShape).background(if (enabled) base else T.raised)
            .drawBehind { if (progress.value > 0f) drawArc(fill, -90f, 360f * progress.value, useCenter = true) }
            .semantics {
                contentDescription = label
                role = Role.Button
                if (enabled) onClick(label) { done(); true }
            }
            .pointerInput(enabled, holdMs) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown()
                    var held = false
                    val job = scope.launch {
                        progress.snapTo(0f)
                        progress.animateTo(1f, tween(holdMs, easing = LinearEasing))
                        held = true
                        dev.sharptalons.obsdirector.core.Feedback.tap()
                        done()
                        progress.snapTo(0f)
                    }
                    // the hold ends with the finger: also when this gesture is torn down mid-hold (the key turned off as
                    // the connection dropped), so the action can never fire after the finger has gone
                    try {
                        val up = waitForUpOrCancellation()
                        // a tap, not a hold: say why nothing happened, instead of looking broken
                        if (!held && up != null) dev.sharptalons.obsdirector.core.Director.toast(holdMessage(label, holdMs))
                    } finally {
                        if (!held) job.cancel()
                        scope.launch { progress.animateTo(0f, tween(150)) }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (!enabled) T.muted else if (progress.value > 0.5f) Color.White else tint, modifier = Modifier.size(size * 0.46f))
    }
}

/** A round 48 dp icon button that acts on a tap; [filled] puts the icon on a light circle. */
@Composable
fun TapIconButton(icon: ImageVector, label: String, tint: Color, filled: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(if (filled) T.text else T.raised)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (!enabled) T.muted else tint, modifier = Modifier.size(22.dp))
    }
}

/** "Hold to stop recording" becomes "Hold for 1 second to stop the recording." */
fun holdMessage(label: String, holdMs: Int): String =
    label.replaceFirst(Regex("^Hold to "), "Hold for ${holdWords(holdMs)} to ").replace(Regex(" recording$"), " the recording") + "."

/** "14:05" for [at], in the phone's language; read so the text follows a language change. */
@androidx.compose.runtime.Composable
internal fun clockText(at: Long): String {
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    return androidx.compose.runtime.remember(at, locale) {
        java.text.SimpleDateFormat("HH:mm", locale).format(java.util.Date(at))
    }
}
