package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.soundOnlyWords
import dev.sharptalons.obsdirector.core.stageLine

/**
 * Stage mode: one thumb, in the dark, without looking twice. True black and dim inks, the screen kept on and turned
 * down. The time big, the level, one line; at the bottom within reach a tall Start clip that becomes End clip (with
 * the clip's own time) while one runs, and under it Clip that or Cancel clip. Landscape and short screens: the time
 * left, the keys right, never below 96 dp.
 */
@Composable
fun StageScreen(onExit: () -> Unit) {
    val settings by Prefs.settings.collectAsState()
    // Dim the screen and keep it on while Stage mode is up.
    val activity = androidx.activity.compose.LocalActivity.current
    DisposableEffect(Unit) {
        val w = activity?.window
        val before = w?.attributes?.screenBrightness
        w?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        w?.attributes = w?.attributes?.apply { screenBrightness = 0.15f }
        onDispose {
            w?.attributes = w?.attributes?.apply { screenBrightness = before ?: -1f }
            if (!settings.keepScreenOn) w?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().semantics { paneTitle = "Stage mode" }.background(Stage.ground).windowInsetsPadding(WindowInsets.safeDrawing)
        .padding(horizontal = 20.dp, vertical = 12.dp)) {
        val side = maxWidth > maxHeight || maxHeight < 480.dp
        // about 250 dp tall, less when the screen is short; never below 96
        val big = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
        val keyH: Dp = (maxHeight * (if (big) 0.26f else 0.34f)).coerceIn(96.dp, 250.dp)
        // why a hold of the key saved nothing, for a few seconds in the line's place
        var why by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(why) { if (why != null) { kotlinx.coroutines.delay(4000); why = null } }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            StageTop(onExit)
            if (side) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)) { StageInfo(why) }
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    StageKey(Modifier.fillMaxWidth().weight(1f).heightIn(min = 96.dp), compact = true) { why = it }
                    StageSecond()
                }
            } else {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically)) { StageInfo(why) }
                StageKey(Modifier.fillMaxWidth().heightIn(min = keyH), compact = keyH < 160.dp) { why = it }
                StageSecond()
            }
        }
    }
}

/** What OBS is doing, as a dot and words (what it last saw without a connection), and Exit stage mode. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun StageTop(onExit: () -> Unit) {
    val status by Director.status.collectAsState()
    val link by Director.link.collectAsState()
    val lost = link != LinkState.CONNECTED
    val seen by Director.statusSeen.collectAsState()
    val pc = Director.pc.collectAsState().value?.name
    val stack = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        itemVerticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.then(if (stack) Modifier.fillMaxWidth() else Modifier.weight(1f)).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(if (lost) T.warning else if (status.recActive && !status.recPaused) Stage.rec else Stage.muted))
            Spacer(Modifier.width(10.dp))
            Text(if (lost) "No connection to ${pc ?: "the PC"} · last seen ${if (status.recActive) "recording" else "stopped"}"
                // before OBS's first word it promises nothing, as Monitor does
                else if (!seen) "Waiting for OBS…"
                else listOf(if (status.recActive) (if (status.recPaused) "PAUSED" else "REC") else "NOT RECORDING", pc ?: "OBS").joinToString(" · "),
                style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = if (lost) T.warning else Stage.muted))
        }
        Text("Exit stage mode", style = Type.body.copy(color = Stage.exitInk, fontWeight = FontWeight.SemiBold),
            modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(Stage.exit)
                .clickable(role = Role.Button, onClick = onExit).padding(horizontal = 18.dp).wrapContentHeight())
    }
}

/** The time, the two level bars (or why there are none) and the one line. */
@Composable
private fun ColumnScope.StageInfo(why: String?) {
    val status by Director.status.collectAsState()
    val link by Director.link.collectAsState()
    val listening by Director.listening.collectAsState()
    val lost = link != LinkState.CONNECTED
    StageTime(status.recActive && !lost, status.fileTimeMs, muted = lost)
    if (listening && !lost) StageMeter()
    else Text("Level shows while you listen", style = Type.bodyLarge.copy(color = Stage.hint), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    StageLine(why)
}

@Composable
private fun StageMeter() {
    val levels by Director.levels.collectAsState()
    ObsMeter(levels, true, barHeight = 6.dp, showScale = false, dim = true)
}

/** "4 clips so far · last one saved 0:42", "Clip 5 started 11:25:58", "Still clipping? 12 min so far", "0:42 saved · note it later in Recordings". */
@Composable
private fun StageLine(why: String?) {
    val recordings by ClipStore.recordings.collectAsState()
    val clipStart by Director.clipStart.collectAsState()
    val stillMin by Director.stillClipping.collectAsState()
    val saved by Director.savedMessage.collectAsState()
    val note by Director.noteFor.collectAsState()
    val session = recordings.firstOrNull { it.file == Director.sessionId }
    val clips = session?.clips.orEmpty()
    val running = clipStart != null
    // only with a session to clip from, as the Start clip key above it
    val noVideo = remember { Director.noVideoNow }.collectAsState(null).value.takeIf { Director.sessionId != null }
    val name = Director.nextClipName()
    val text = why ?: stageLine(running, stillMin, "$name started " + (session?.let { clockAt(it, clipStart ?: 0) } ?: ""),
        note?.second?.let { clipLength(it.keptMs) }, saved, clips.size, clips.maxByOrNull { it.createdAt }?.let { clipLength(it.keptMs) }, noVideo, name)
    val amber = running && stillMin > 0 || noVideo != null && text == soundOnlyWords(noVideo, name.takeIf { running })
    Text(text, style = Type.body.copy(fontSize = 20.sp, lineHeight = 27.sp, color = if (amber) Tints.amber.ink else Stage.hint), textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite })
}

/** Start clip, about 250 dp tall (held a second: Clip that); while a clip runs the same key, brighter, shows its own time and End clip. Grey and saying why when it can't. */
@Composable
private fun StageKey(modifier: Modifier, compact: Boolean, say: (String) -> Unit) {
    val clipStart by Director.clipStart.collectAsState()
    val link by Director.link.collectAsState()
    val obsClosed by Director.obsClosed.collectAsState()
    val running = clipStart != null
    val lost = link != LinkState.CONNECTED
    val enabled = !lost && Director.sessionId != null && !obsClosed
    val why = when { lost -> "No connection to ${Director.pc.value?.name ?: "the PC"}"; obsClosed -> "OBS is closed"; else -> "Waiting for OBS" }
    Column(
        modifier.clip(RoundedCornerShape(40.dp)).background(when { running -> T.primaryContainer; enabled -> Stage.clip; else -> Stage.surface })
            .clipPress(enabled, running, if (running) "End clip" else if (enabled) "Start clip, ${Director.nextClipName()}" else "Start clip, $why",
                40.dp, Stage.clipInk, { nothingToSave(if (enabled) null else dev.sharptalons.obsdirector.core.DockLine(why, null), enabled) }, say),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        if (running) {
            StageLength(compact)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Stop, null, tint = Stage.clipInk, modifier = Modifier.size(24.dp))
                Text("End clip", style = Type.body.copy(fontSize = 24.sp, fontWeight = FontWeight.Medium, color = Stage.clipInk), textAlign = TextAlign.Center)
            }
        } else {
            Icon(Icons.Outlined.ContentCut, null, tint = if (enabled) Stage.clipInk else Stage.muted, modifier = Modifier.size(if (compact) 28.dp else 48.dp))
            Text("Start clip", style = Type.body.copy(fontSize = if (compact) 24.sp else 32.sp, fontWeight = FontWeight.SemiBold, color = if (enabled) Stage.clipInk else Stage.muted),
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
            if (!enabled) Text(why, style = Type.bodyLarge.copy(color = Stage.hint), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp, start = 12.dp, end = 12.dp))
        }
    }
}

/** Under the key, 64 dp: Clip that · last 30 s while idle, Cancel clip while one runs (with the same Undo as on Monitor). */
@Composable
private fun StageSecond() {
    val clipStart by Director.clipStart.collectAsState()
    val undoable by Director.cancelUndoable.collectAsState()
    // after Cancel, for as long as Monitor's Undo lasts, the same place offers it here
    if (clipStart == null && undoable) Text("Undo cancel", style = Type.bodyLarge.copy(color = Stage.text, fontWeight = FontWeight.Medium), textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(32.dp)).background(Stage.surface)
            .clickable(role = Role.Button) { Director.undoCancelClip() }.wrapContentHeight())
    else if (clipStart != null) Text("Cancel clip", style = Type.bodyLarge.copy(color = Stage.text, fontWeight = FontWeight.Medium), textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(32.dp)).background(Stage.surface)
            .clickable(role = Role.Button) { Director.cancelClip() }.wrapContentHeight())
    else ClipLastButton(Modifier.fillMaxWidth().height(64.dp), ink = Stage.text, bg = Stage.surface)
}

/** The recording's time, 76 sp tabular; it shrinks to fit one line when the phone's text is set large. */
@Composable
private fun StageTime(running: Boolean, fileTimeMs: Long, muted: Boolean) {
    if (running) rememberTicker()
    BasicText(Director.tc(if (running) Director.nowFileTimeMs() else fileTimeMs),
        style = Type.timecode.copy(fontWeight = FontWeight.Normal, letterSpacing = (-2).sp, color = if (muted) Stage.muted else Stage.time, textAlign = TextAlign.Center),
        maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = 76.sp), modifier = Modifier.fillMaxWidth())
}

/** The running clip's own time on the key, sized to fit like the time above. */
@Composable
private fun StageLength(compact: Boolean) {
    rememberTicker()
    BasicText(clipLength(Director.runningClipMs()),
        style = Type.timecode.copy(fontWeight = FontWeight.Medium, letterSpacing = (-2).sp, color = Stage.clipInk, textAlign = TextAlign.Center),
        maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = if (compact) 44.sp else 76.sp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
}
