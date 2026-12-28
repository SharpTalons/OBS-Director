package dev.sharptalons.obsdirector.ui

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.core.Prefs
import kotlin.math.roundToInt

/** Whether the phone asks for a stronger contrast: the see-through grounds over the spectrum are then solid. */
@Composable
private fun solidGrounds(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Build.VERSION.SDK_INT >= 34 && (context.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager).contrast > 0f ||
                android.provider.Settings.Secure.getInt(context.contentResolver, "high_text_contrast_enabled", 0) == 1
        }.getOrDefault(false)
    }
}

/**
 * The sound's spectrum over the whole screen, turned to landscape with the system bars hidden. Over it, top left, Exit full
 * screen and the clip's name; along the foot a see-through panel with the player's own keys, times and waveform, which slides
 * away to the right and leaves one key to bring it back (remembered; it never goes by itself). Exit full screen, Back and Escape
 * go back to the player page. The sound and the graph carry on through both ([memory]).
 */
@Composable
internal fun FullScreenSpectrum(m: PageModel, context: Context, memory: GraphMemory) {
    Immersive(upright = false, underCutouts = true)
    val view = LocalView.current
    DisposableEffect(m.playing) {
        view.keepScreenOn = m.playing
        onDispose { view.keepScreenOn = false }
    }
    androidx.activity.compose.BackHandler { PlayerUi.fullGraph.value = false }
    val away = Prefs.settings.collectAsState().value.spectrumControlsAway
    val still = reduceMotion()
    /** 1: the panel is in place; 0: it is away */
    val open = remember { Animatable(if (away) 0f else 1f) }
    LaunchedEffect(away) { val to = if (away) 0f else 1f; if (still) open.snapTo(to) else open.animateTo(to, tween(250)) }
    val panelThere by remember { derivedStateOf { open.value > 0f } }
    // the key that takes the pressed one's place has the focus (keyboard, screen reader)
    val hideKey = remember { FocusRequester() }
    val showKey = remember { FocusRequester() }
    var pressed by remember { mutableStateOf(false) }
    val spoken = remember { (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager).isTouchExplorationEnabled }
    LaunchedEffect(away) {
        if (!pressed) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        runCatching { (if (away) showKey else hideKey).requestFocus() }
    }
    fun put(gone: Boolean) { pressed = true; Prefs.update { it.copy(spectrumControlsAway = gone) } }
    val ground = if (solidGrounds()) SpectrumColours.panel else SpectrumColours.panel.copy(alpha = FullPanel.GROUND)
    var scrub by remember(m.key) { mutableStateOf<Long?>(null) }
    val at = scrub ?: m.posMs.coerceIn(0, m.lenMs)

    BoxWithConstraints(Modifier.fillMaxSize().testTag("player-page").background(SpectrumColours.ground)) {
        val density = LocalDensity.current
        val safe = WindowInsets.safeDrawing
        val direction = LocalLayoutDirection.current
        val insets = GraphInsets(safe.getLeft(density, direction).toFloat(), safe.getTop(density).toFloat(),
            safe.getRight(density, direction).toFloat(), safe.getBottom(density).toFloat())
        val left = with(density) { insets.left.toDp() }
        val top = with(density) { insets.top.toDp() }
        val right = with(density) { insets.right.toDp() }
        val bottom = with(density) { insets.bottom.toDp() }

        // ---- the controls' shape at this size and text
        val measurer = rememberTextMeasurer()
        val timeStyle = Type.monoSmall.copy(fontWeight = FontWeight.Bold, color = Color.White)
        val time = with(density) { measurer.measure(playTime(m.lenMs), timeStyle).size.width.toDp() }
        val inner = maxWidth - left - right - 24.dp - 24.dp
        val oneRow = FullPanel.oneRow(maxWidth.value, inner.value, time.value)
        val tight = !oneRow && FullPanel.tight(inner.value)

        var panelHeight by remember { mutableIntStateOf(0) }
        /** where the toggle's middle is, up from the panel's foot: the key left behind stands there */
        val toggleAt = if (oneRow) with(density) { (panelHeight / 2).toDp() } else 8.dp + (if (tight) 30.dp else 34.dp)
        val cover = remember { GraphCover() }
        val screen = constraints.maxHeight
        LaunchedEffect(away, oneRow, tight, panelHeight, screen, insets) {
            snapshotFlow { open.value }.collect { shown ->
                with(density) {
                    val panel = insets.bottom + 12.dp.toPx() + panelHeight
                    cover.foot = if (shown > 0f) insets.bottom + (panel - insets.bottom) * shown else 0f
                    cover.panel = if (shown > 0f) panel else 0f
                    val middle = screen - insets.bottom - 12.dp.toPx() - toggleAt.toPx()
                    cover.keyTop = if (shown > 0f) 0f else middle - 24.dp.toPx()
                    cover.keyBottom = if (shown > 0f) 0f else middle + 24.dp.toPx()
                }
            }
        }
        // ---- the sound: its live spectrum, or the clip's waveform between the top controls and the panel
        val wave = Prefs.settings.collectAsState().value.playerWave
        var switchSize by remember { mutableStateOf(IntSize.Zero) }
        cover.head = insets.top + with(density) { 8.dp.toPx() } + switchSize.height
        if (wave) PlayerWave(m, scrub, memory, Modifier.fillMaxSize().padding(start = left, end = right),
            onScrub = { scrub = it }, onSeek = { scrub = null; seekTo(m, it) }, top = { cover.head }, foot = { maxOf(cover.foot, insets.bottom) })
        else SpectrumGraph(Modifier.fillMaxSize(), memory, insets, cover)

        // ---- top left: out again, and what is playing
        Row(Modifier.align(AbsoluteAlignment.TopLeft).padding(start = left + 12.dp, top = top + 8.dp)
            // short of the numbers at the right
            .widthIn(max = (maxWidth - left - right - 36.dp - with(density) { switchSize.width.toDp() }).coerceAtLeast(120.dp)).background(ground, RoundedCornerShape(24.dp)).border(1.dp, SpectrumColours.edge, RoundedCornerShape(24.dp)),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { PlayerUi.fullGraph.value = false }
                .semantics { contentDescription = "Exit full screen" }, contentAlignment = Alignment.Center) {
                EdgedIcon(Icons.Outlined.FullscreenExit, Color.White, Modifier.size(28.dp))
            }
            EdgedText(m.title, Type.bodyLarge.copy(color = Color.White, fontWeight = FontWeight.Medium), Modifier.padding(start = 2.dp, end = 16.dp))
        }

        // ---- top right: which picture
        PictureSwitch(wave, Modifier.align(AbsoluteAlignment.TopRight).padding(end = right + 12.dp, top = top + 8.dp).onSizeChanged { switchSize = it }, ground)

        // ---- along the foot: the panel, or the one key it leaves
        if (panelThere) {
            val toggle = @Composable {
                FootKey(Icons.Outlined.ChevronRight, "Hide the controls", Modifier.focusRequester(hideKey), spoken) { put(true) }
            }
            val keys = @Composable { modifier: Modifier -> Keys(m, context, modifier, big = false, onDark = true, tight = tight, edged = true) }
            val times = @Composable { modifier: Modifier ->
                Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EdgedText(playTime(at), timeStyle)
                    SoundSeekBar(m.lenMs, at, m.loudness, 48.dp, m.title, onScrub = { scrub = it }, onSeek = { scrub = null; seekTo(m, it) },
                        modifier = Modifier.weight(1f), light = true, unplayed = Color.White.copy(alpha = FullPanel.UNPLAYED), edged = true)
                    EdgedText(playTime(m.lenMs), timeStyle)
                }
            }
            // (its ground is painted, not clipped to: the time over a dragged finger stands above it)
            val panel = Modifier.align(Alignment.BottomCenter).padding(start = left + 12.dp, end = right + 12.dp, bottom = bottom + 12.dp)
                .offset { IntOffset(((1f - open.value) * (constraints.maxWidth)).roundToInt(), 0) }
                .onSizeChanged { panelHeight = it.height }.testTag("spectrum-panel").fillMaxWidth()
                .background(ground, RoundedCornerShape(24.dp)).border(1.dp, SpectrumColours.edge, RoundedCornerShape(24.dp)).padding(horizontal = 12.dp)
            if (oneRow) Row(panel.heightIn(min = 80.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                keys(Modifier.width(FullPanel.KEYS.dp))
                times(Modifier.weight(1f))
                toggle()
            } else Column(panel.padding(vertical = 8.dp)) {
                times(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { keys(Modifier.widthIn(max = 440.dp)) }
                    toggle()
                }
            }
        }
        if (away) Box(Modifier.align(AbsoluteAlignment.BottomRight).padding(end = right + 12.dp, bottom = bottom + 12.dp + (toggleAt - 24.dp).coerceAtLeast(0.dp))
            .background(ground, CircleShape).border(1.dp, SpectrumColours.edge, CircleShape)) {
            FootKey(Icons.Outlined.ChevronLeft, "Show the controls", Modifier.focusRequester(showKey), spoken) { put(false) }
        }

        // ---- at the end, the next clip, above the panel and the frequencies
        val next = m.next
        val r = m.r
        if (m.ended && next != null && r != null) {
            val labels = with(density) { Type.tiny.lineHeight.toDp() } + 12.dp
            val panel = if (away) 0.dp else 12.dp + with(density) { panelHeight.toDp() }
            NextCard(next, r, Modifier.align(Alignment.BottomCenter).padding(start = left + 72.dp, end = right + 72.dp, bottom = bottom + panel + labels)) {
                playOther(m, next, context)
            }
        }
    }
}

/** A 48 key of the panel. [spoken]: a screen reader is on, so it can be given the focus by touch too. */
@Composable
private fun FootKey(icon: ImageVector, label: String, modifier: Modifier, spoken: Boolean, onClick: () -> Unit) {
    Box(modifier.then(if (spoken) Modifier.focusProperties { canFocus = true } else Modifier).size(48.dp).clip(CircleShape)
        .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        EdgedIcon(icon, Color.White, Modifier.size(30.dp))
    }
}

/** One line of words with a soft dark edge, to read over the graph without a darker ground. */
@Composable
internal fun EdgedText(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val edge = with(LocalDensity.current) { 3.dp.toPx() }
    Box(modifier) {
        // the edge first: the same words stroked, said to nobody
        Text(text, style = style.copy(color = Color.Black.copy(alpha = FullPanel.EDGE), drawStyle = Stroke(edge, join = StrokeJoin.Round)),
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.clearAndSetSemantics { })
        Text(text, style = style.copy(shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = edge * 2)), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

/** An icon with the same dark edge: a few faint dark copies just round it. */
@Composable
internal fun EdgedIcon(icon: ImageVector, tint: Color, modifier: Modifier) {
    val dark = Color.Black.copy(alpha = 0.24f * tint.alpha)
    Box(modifier) {
        for (x in -1..1) for (y in -1..1) if (x != 0 || y != 0) Icon(icon, null, tint = dark, modifier = Modifier.matchParentSize().offset((x * 1.25f).dp, (y * 1.25f).dp))
        Icon(icon, null, tint = tint, modifier = Modifier.matchParentSize())
    }
}
