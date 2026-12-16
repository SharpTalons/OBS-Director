package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Feedback
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.TheaterComedy
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.audio.Levels
import dev.sharptalons.obsdirector.core.FoundPc
import dev.sharptalons.obsdirector.core.LinkState
import kotlin.math.max

/** The rounded card every section sits in. */
@Composable
fun Section(modifier: Modifier = Modifier, padding: Dp = 18.dp, gap: Dp = 14.dp, color: Color = T.surface, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(color).padding(padding),
        verticalArrangement = Arrangement.spacedBy(gap),
        content = content,
    )
}

/** A screen title, announced as a heading. */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier, sub: String? = null) {
    Column(modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp)) {
        // Material You's large title: big, regular weight, under the top bar
        Text(text, style = Type.display, modifier = Modifier.semantics { heading() })
        if (sub != null) Text(sub, style = Type.small.copy(fontSize = 14.sp, color = T.text2), modifier = Modifier.padding(top = 6.dp))
    }
}

/** A small coloured group label, announced as a heading. */
@Composable
fun GroupLabel(text: String, modifier: Modifier = Modifier) {
    // Material You's list subheader: the primary colour
    Text(text, style = Type.label.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = T.primary),
        modifier = modifier.padding(start = 8.dp, top = 16.dp, bottom = 8.dp).semantics { heading() })
}

/** A plain grey icon at the start of a row. Colour is kept for status, so the icon has no tinted square. */
@Composable
fun LeadIcon(icon: ImageVector, size: Dp = 24.dp, iconSize: Dp = 20.dp) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = T.muted, modifier = Modifier.size(iconSize))
    }
}

/**
 * The bar across the top of every screen: the app, the PC and how the link is, Stage mode and
 * the connect icon. [waiting] is the "Waiting for Allow in OBS" text while that's happening.
 */
@Composable
fun HeadBar(link: LinkState, pc: FoundPc?, latencyMs: Int, waiting: String?, onStage: () -> Unit, onConnect: () -> Unit,
            onDisconnect: () -> Unit = {}, onExit: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AppMark(link, onDisconnect, onExit)
        Column(Modifier.weight(1f)) {
            Text("OBS Director", style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(
                    when (link) { LinkState.CONNECTED -> T.positive; LinkState.CONNECTING, LinkState.LOST -> T.warning; else -> T.muted }))
                Spacer(Modifier.width(6.dp))
                Text(
                    when (link) {
                        LinkState.CONNECTED -> "${pc?.name ?: "OBS PC"} · $latencyMs ms"
                        LinkState.CONNECTING -> if (waiting != null) "Waiting for Allow in OBS on ${pc?.name ?: "the PC"}" else "Connecting to ${pc?.name ?: pc?.ip ?: "the PC"}…"
                        LinkState.LOST -> "${pc?.name ?: "OBS PC"} · reconnecting"
                        LinkState.DISCONNECTED -> "Not connected"
                    },
                    style = Type.small, maxLines = 1,
                )
            }
        }
        RoundIcon(Icons.Outlined.TheaterComedy, "Stage mode", T.text2, onStage)
        val (icon, tint, label) = when (link) {
            LinkState.CONNECTED -> Triple(Icons.Outlined.CastConnected, T.positive, "Connected. Change or disconnect")
            LinkState.CONNECTING, LinkState.LOST -> Triple(Icons.Outlined.Cast, T.warning, "Connecting")
            LinkState.DISCONNECTED -> Triple(Icons.Outlined.Cast, T.accent, "Connect to OBS")
        }
        RoundIcon(icon, label, tint, onConnect)
    }
}

/** How long the app's mark is held to disconnect, and to close the app. */
private const val HOLD_DISCONNECT_MS = 1000L
private const val HOLD_EXIT_MS = 2500L

/**
 * The app's own mark, a white rounded square with a red record dot, and a hold-to-act button:
 * held for 1 s it disconnects from the PC (when connected), and held on to 2.5 s it closes the
 * app, as Back does. A ring round it fills while it's held, white up to the disconnect and red
 * on to the close, so it shows what letting go now would leave done. A tap says how it works.
 */
@Composable
private fun AppMark(link: LinkState, onDisconnect: () -> Unit, onExit: () -> Unit) {
    var held by remember { mutableFloatStateOf(0f) } // 0..1 of HOLD_EXIT_MS
    val linkNow by rememberUpdatedState(link)
    val disconnect by rememberUpdatedState(onDisconnect)
    val exit by rememberUpdatedState(onExit)
    val split = HOLD_DISCONNECT_MS.toFloat() / HOLD_EXIT_MS
    Box(
        Modifier.size(48.dp)
            .semantics {
                contentDescription = "OBS Director. Hold to disconnect; keep holding to close the app"
                customActions = listOfNotNull(
                    if (link != LinkState.DISCONNECTED) CustomAccessibilityAction("Disconnect") { disconnect(); true } else null,
                    CustomAccessibilityAction("Close the app") { exit(); true },
                )
            }
            .pointerInput(Unit) {
                coroutineScope {
                    awaitEachGesture {
                        awaitFirstDown()
                        val t0 = android.os.SystemClock.uptimeMillis()
                        val job = launch {
                            var disconnected = false
                            while (true) {
                                val t = withFrameNanos { android.os.SystemClock.uptimeMillis() } - t0
                                held = (t.toFloat() / HOLD_EXIT_MS).coerceIn(0f, 1f)
                                if (!disconnected && t >= HOLD_DISCONNECT_MS) {
                                    disconnected = true
                                    if (linkNow != LinkState.DISCONNECTED) {
                                        Feedback.detent()
                                        disconnect()
                                        Director.toast("Disconnected. Keep holding to close the app")
                                    }
                                }
                                if (t >= HOLD_EXIT_MS) { Feedback.detent(); exit(); break }
                            }
                        }
                        waitForUpOrCancellation()
                        job.cancel()
                        held = 0f
                        if (android.os.SystemClock.uptimeMillis() - t0 < 400)
                            Director.toast("Hold to disconnect; keep holding to close the app")
                    }
                }
            }
            .drawBehind {
                if (held <= 0f) return@drawBehind
                val w = 3.dp.toPx()
                val inset = w / 2 + 1.dp.toPx()
                val box = Size(size.width - inset * 2, size.height - inset * 2)
                val tl = Offset(inset, inset)
                drawArc(T.control, -90f, 360f, false, tl, box, style = Stroke(w))
                drawArc(T.text, -90f, 360f * minOf(held, split), false, tl, box, style = Stroke(w, cap = StrokeCap.Round))
                if (held > split) drawArc(T.negative, -90f + 360f * split, 360f * (held - split), false, tl, box, style = Stroke(w, cap = StrokeCap.Round))
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(T.surface).border(2.dp, T.text, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(T.negative))
        }
    }
}

@Composable
fun RoundIcon(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Box(
        // Material You's standard icon button: no container, just the icon
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp)) }
}

/**
 * The mix meter, drawn like OBS's: sample peaks on a -60 to 0 dB scale, green to -20 dB, yellow
 * to -9 dB, red above, falling back at OBS's default rate and holding the highest peak for 20 s.
 * It draws on its own canvas, so 60 updates a second never recompose the screen around it.
 */
@Composable
fun ObsMeter(levels: Levels, active: Boolean, modifier: Modifier = Modifier, barHeight: Dp = 10.dp, showScale: Boolean = true, dim: Boolean = false) {
    val latest by rememberUpdatedState(levels)
    var shownL by remember { mutableFloatStateOf(-60f) }
    var shownR by remember { mutableFloatStateOf(-60f) }
    var holdL by remember { mutableFloatStateOf(-60f) }
    var holdR by remember { mutableFloatStateOf(-60f) }
    var holdAtL by remember { mutableLongStateOf(0L) }
    var holdAtR by remember { mutableLongStateOf(0L) }
    LaunchedEffect(active) {
        var last = 0L
        // once listening stops and the bars have fallen, the meter stops drawing frames
        while (active || shownL > -60f || shownR > -60f) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0f else (now - last) / 1e9f
                last = now
                val inL = if (active) latest.leftDb.coerceIn(-60f, 0f) else -60f
                val inR = if (active) latest.rightDb.coerceIn(-60f, 0f) else -60f
                shownL = max(inL, shownL - DECAY_DB_PER_S * dt)
                shownR = max(inR, shownR - DECAY_DB_PER_S * dt)
                val ms = now / 1_000_000
                if (shownL >= holdL || ms - holdAtL > HOLD_MS) { holdL = shownL; holdAtL = ms }
                if (shownR >= holdR || ms - holdAtR > HOLD_MS) { holdR = shownR; holdAtR = ms }
            }
        }
        holdL = -60f; holdR = -60f
    }
    val peak = max(holdL, holdR)
    Column(modifier.semantics {
        contentDescription = "Mix level"
        stateDescription = if (!active) "Not listening" else "Left ${shownL.toInt()} dB, right ${shownR.toInt()} dB, peak ${"%.1f".format(peak)} dB"
    }, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        MeterBar(shownL, holdL, barHeight, dim)
        MeterBar(shownR, holdR, barHeight, dim)
        if (showScale) {
            // a tick every 5 dB, a number every 10 dB, like the scale beside OBS's own meter
            val tick = T.muted
            Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                for (d in 0..12) {
                    val x = (size.width * d / 12f).coerceIn(0.5f, size.width - 0.5f)
                    drawRect(tick, Offset(x - 0.5f, 0f), Size(1f, if (d % 2 == 0) size.height else size.height / 2))
                }
            }
            Box(Modifier.fillMaxWidth().height(14.dp).clearAndSetSemantics { }) {
                val st = Type.label.copy(fontSize = 11.sp)
                for (d in 0..6) {
                    val db = -60 + d * 10
                    val text = if (db == 0) "0" else "−${-db}"
                    val align = when (d) { 0 -> Alignment.CenterStart; 6 -> Alignment.CenterEnd; else -> BiasAlignment(2 * d / 6f - 1f) }
                    Text(text, style = st, modifier = Modifier.align(align))
                }
            }
        }
    }
}

/** Peak readout for next to the meter, e.g. "-14.2 dB". */
fun peakLabel(levels: Levels, active: Boolean): String =
    if (!active) "off" else "%.1f dB".format(max(levels.leftDb, levels.rightDb).coerceIn(-60f, 0f)).replace("-", "−")

private const val DECAY_DB_PER_S = 23.53f // OBS's default "Fast" decay
private const val HOLD_MS = 20_000L       // OBS's default peak hold

private fun BiasAlignment(h: Float) = androidx.compose.ui.BiasAlignment(h, 0f)

@Composable
private fun MeterBar(db: Float, holdDb: Float, height: Dp, dim: Boolean) {
    Canvas(Modifier.fillMaxWidth().height(height)) {
        val w = size.width
        val h = size.height
        val g = w * 40f / 60f   // -20 dB
        val y = w * 51f / 60f   // -9 dB
        val lit = w * ((db + 60f) / 60f).coerceIn(0f, 1f)
        val on = if (dim) listOf(Stage.green, Stage.yellow, Stage.red) else listOf(MeterColors.green, MeterColors.yellow, MeterColors.red)
        val off = if (dim) listOf(Stage.track, Stage.track, Stage.track) else listOf(MeterColors.greenOff, MeterColors.yellowOff, MeterColors.redOff)
        val zones = listOf(0f to g, g to y, y to w)
        zones.forEachIndexed { i, (a, b) ->
            drawRect(off[i], Offset(a, 0f), Size(b - a, h))
            if (lit > a) drawRect(on[i], Offset(a, 0f), Size(minOf(lit, b) - a, h))
        }
        if (!dim && holdDb > -60f) {
            val x = w * ((holdDb + 60f) / 60f).coerceIn(0f, 1f)
            drawRect(Color.White, Offset((x - 1f).coerceAtLeast(0f), 0f), Size(2f, h))
        }
    }
}

/**
 * The big Clip button. While a clip runs, it shows the clip's length large inside it.
 * [lengthText] is like "1:12" (the lead time counts: a clip starts before the tap).
 */
@Composable
fun ClipButton(running: Boolean, lengthText: String, enabled: Boolean, hint: String, modifier: Modifier = Modifier, height: Dp = 88.dp, onClick: () -> Unit) {
    if (running) {
        Row(
            modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(16.dp)).background(T.negative)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = "End clip, $lengthText long" }
                .padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text("End clip", style = Type.body.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold, color = T.onRec))
                Text("clip length", style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = T.onRec))
            }
            Text(lengthText, style = Type.timecode.copy(fontSize = 40.sp, fontWeight = FontWeight.Bold, color = T.onRec, letterSpacing = (-1).sp))
        }
    } else {
        Column(
            modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(16.dp))
                .border(2.dp, if (enabled) T.negative else T.control, RoundedCornerShape(16.dp))
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Text("Start clip", style = Type.body.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (enabled) T.text else T.muted))
            Text(hint, style = Type.small.copy(fontSize = 14.sp), modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** A clip's length as "m:ss" (with hours if it ever gets that long). */
fun clipLength(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** A list row that opens a choice, a switch row, or a plain information row, with a grey icon. */
@Composable
fun SettingItem(icon: ImageVector, label: String, divider: Boolean, value: String? = null, checked: Boolean? = null, onClick: (() -> Unit)? = null) {
    Column {
        // Material You's grouped list: items split by a 2 dp gap in the background colour
        if (divider) Spacer(Modifier.fillMaxWidth().height(2.dp).background(T.ground))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp)
                .then(
                    when {
                        checked != null && onClick != null -> Modifier.clickable(role = Role.Switch, onClick = onClick).semantics { stateDescription = if (checked) "On" else "Off" }
                        onClick != null -> Modifier.clickable(role = Role.Button, onClick = onClick)
                        else -> Modifier
                    }
                )
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // a tonal circle behind the icon (Material You)
            Box(Modifier.size(40.dp).clip(CircleShape).background(T.secondaryContainer), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = T.onSecondaryContainer, modifier = Modifier.size(22.dp))
            }
            // The name takes the room it needs; a long value ("Automatic · Bluetooth · oraimo
            // Necklace Lite") stays on its line and is cut short with "…" rather than wrapping.
            Text(label, style = Type.body.copy(fontSize = 16.sp), modifier = Modifier.weight(1f))
            when {
                checked != null -> androidx.compose.material3.Switch(checked, null, colors = switchColors(), thumbContent = { SwitchCheck(checked) })
                value != null -> Row(Modifier.widthIn(max = 170.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(value, style = Type.body.copy(color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f, fill = false))
                    // values line up whether or not they have an arrow
                    if (onClick != null) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = T.muted, modifier = Modifier.size(18.dp))
                    else Spacer(Modifier.width(18.dp))
                }
            }
        }
    }
}

/** A short sheet from the bottom with one choice per row. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChoiceSheet(title: String, options: List<String>, current: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = Type.cardTitle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), modifier = Modifier.padding(bottom = 4.dp).semantics { heading() })
            options.forEach { o ->
                val on = o == current
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp)).background(T.sunken)
                        .border(2.dp, if (on) T.accent else T.control, RoundedCornerShape(14.dp))
                        .clickable(role = Role.RadioButton) { onPick(o) }.semantics { selected = on }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(20.dp).clip(CircleShape).border(2.dp, if (on) T.accent else T.control, CircleShape), contentAlignment = Alignment.Center) {
                        if (on) Box(Modifier.size(10.dp).clip(CircleShape).background(T.accent))
                    }
                    Text(o, style = Type.body.copy(fontSize = 16.sp))
                }
            }
        }
    }
}


/**
 * Material 3 Expressive's "cookie": a circle with [lobes] soft scallops round its edge, [depth]
 * deep (a share of the radius). Used for play buttons, the player's artwork and the PC's badge.
 */
class CookieShape(private val lobes: Int = 9, private val depth: Float = 0.07f) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density): androidx.compose.ui.graphics.Outline {
        val path = androidx.compose.ui.graphics.Path()
        val r = minOf(size.width, size.height) / 2f
        val cx = size.width / 2f; val cy = size.height / 2f
        val steps = 180
        for (i in 0..steps) {
            val t = 2.0 * Math.PI * i / steps
            val rr = r * (1f - depth) * (1f + depth * kotlin.math.cos(lobes * t).toFloat())
            val x = cx + rr * kotlin.math.cos(t).toFloat(); val y = cy + rr * kotlin.math.sin(t).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return androidx.compose.ui.graphics.Outline.Generic(path)
    }
}

/**
 * Material You's filter chip: an outlined 8 dp rounded label when off; filled with the secondary
 * container and led by a check when on. 48 dp tall to touch, 32 dp to see.
 */
@Composable
fun FilterChipM(label: String, on: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).toggleableChip(on, onClick), contentAlignment = Alignment.Center) {
        Row(Modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(8.dp)).background(if (on) T.secondaryContainer else Color.Transparent)
            .border(1.dp, if (on) T.secondaryContainer else T.outlineVariant, RoundedCornerShape(8.dp))
            .padding(start = if (on || icon != null) 8.dp else 16.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val ink = if (on) T.onSecondaryContainer else T.text2
            if (on) Icon(Icons.Outlined.Check, null, tint = ink, modifier = Modifier.size(18.dp))
            else if (icon != null) Icon(icon, null, tint = ink, modifier = Modifier.size(18.dp))
            Text(label, style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ink), maxLines = 1)
        }
    }
}

private fun Modifier.toggleableChip(on: Boolean, onClick: () -> Unit) =
    this.clip(RoundedCornerShape(8.dp)).toggleable(value = on, role = Role.Checkbox, onValueChange = { onClick() })

/** A small label on a list item: "Choppy", "OBS sound", or a tag. Filled in a tint, or outlined. */
@Composable
fun SmallLabel(text: String, tint: Tint? = null) {
    Text(text, style = Type.label.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = tint?.ink ?: T.text2), maxLines = 1,
        modifier = Modifier.heightIn(min = 24.dp).clip(RoundedCornerShape(8.dp))
            .then(if (tint != null) Modifier.background(tint.bg) else Modifier.border(1.dp, T.outlineVariant, RoundedCornerShape(8.dp)))
            .padding(horizontal = 8.dp).wrapContentHeight())
}

/**
 * A text field in Material You's pill shape, like the search bar: a 56 dp pill in the highest
 * surface tone with a small label above the text, and room on the right for a mic or a button.
 */
@Composable
fun PillField(value: String, onValue: (String) -> Unit, label: String, modifier: Modifier = Modifier,
              keyboardOptions: androidx.compose.foundation.text.KeyboardOptions = androidx.compose.foundation.text.KeyboardOptions.Default,
              keyboardActions: androidx.compose.foundation.text.KeyboardActions = androidx.compose.foundation.text.KeyboardActions.Default,
              trailing: @Composable (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 60.dp).clip(RoundedCornerShape(30.dp)).background(T.raised).padding(start = 22.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(label, style = Type.label.copy(fontSize = 12.sp, color = if (value.isEmpty()) T.text2 else T.primary))
            androidx.compose.foundation.text.BasicTextField(value, onValue, Modifier.fillMaxWidth().semantics { contentDescription = label },
                singleLine = true, textStyle = Type.body.copy(fontSize = 16.sp, color = T.text),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(T.primary), keyboardOptions = keyboardOptions, keyboardActions = keyboardActions)
        }
        trailing?.invoke()
    }
}

/**
 * Material You's search bar: a 56 dp pill in the highest surface tone, a search icon, the text,
 * then Clear while there is text, or a mic to say what to look for.
 */
@Composable
fun SearchPill(value: String, onValue: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, onStatus: (String) -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).clip(CircleShape).background(T.raised).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Outlined.Search, null, tint = T.text2)
        androidx.compose.foundation.text.BasicTextField(value, onValue, Modifier.weight(1f).semantics { contentDescription = placeholder }, singleLine = true,
            textStyle = Type.body.copy(fontSize = 16.sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(T.primary),
            decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(placeholder, style = Type.body.copy(fontSize = 16.sp, color = T.text2), maxLines = 1)
                inner()
            } })
        if (value.isNotEmpty()) Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { onValue("") }
            .semantics { contentDescription = "Clear the search" }, contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Close, null, tint = T.text2) }
        else VoiceButton(onText = { onValue(it) }, onStatus = onStatus, label = "Hold to say what to search for",
            done = "Searching for what you said.", outlined = false)
    }
}
