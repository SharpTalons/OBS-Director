package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Prefs

/**
 * Stage mode: for a phone propped up in a dark room. Pure black, dim, the screen kept on and
 * turned down; just the timecode, the meter and a big Clip button.
 */
@Composable
fun StageScreen(onExit: () -> Unit) {
    val status by Director.status.collectAsState()
    val link by Director.link.collectAsState()
    val levels by Director.levels.collectAsState()
    val listening by Director.listening.collectAsState()
    val clipStart by Director.clipStart.collectAsState()
    val recordings by ClipStore.recordings.collectAsState()
    val settings by Prefs.settings.collectAsState()
    // the running times read their own ticker (StageTime, StageLength), so the whole screen isn't redrawn 4 times a second
    val saved by Director.savedMessage.collectAsState()
    val note by Director.noteFor.collectAsState()
    val lost = link == LinkState.LOST
    val clips = recordings.firstOrNull { it.file == Director.sessionId }?.clips?.size ?: 0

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

    Column(
        Modifier.fillMaxSize().semantics { paneTitle = "Stage mode" }.background(Stage.ground).windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // a pill saying what OBS is doing; without a connection it says what it last saw, in amber, instead of a REC that looks live
            Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(Stage.surface).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (lost) T.warning else if (status.recActive) Stage.rec else Stage.muted))
                Spacer(Modifier.width(10.dp))
                Text(if (lost) "No connection to ${Director.pc.value?.name ?: "the PC"} · last seen ${if (status.recActive) "recording" else "stopped"}"
                    else listOf(if (status.recActive) (if (status.recPaused) "PAUSED" else "REC") else "NOT RECORDING", Director.pc.value?.name ?: "OBS").joinToString(" · "),
                    style = Type.body.copy(fontWeight = FontWeight.Medium, color = if (lost) T.warning else Stage.muted), maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(Stage.exit)
                .clickable(role = Role.Button, onClick = onExit).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.Close, null, tint = Stage.exitInk, modifier = Modifier.size(18.dp))
                Text("Exit stage mode", style = Type.body.copy(color = Stage.exitInk, fontWeight = FontWeight.SemiBold))
            }
        }
        // landscape: the time and meter on the left, the Clip button filling the right
        val wide = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.let { it.width > it.height }
        val running = clipStart != null
        val obsClosed by Director.obsClosed.collectAsState()
        val enabled = !lost && Director.sessionId != null && !obsClosed
        val stillMin by Director.stillClipping.collectAsState()
        val info: @Composable (Modifier) -> Unit = { m -> Column(m, verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterVertically)) {
            StageTime(status.recActive && !lost, status.fileTimeMs)
            // the level only while listening: an empty meter would look like a silent mix
            if (listening && !lost) ObsMeter(levels, true, barHeight = 6.dp, showScale = false, dim = true)
            else Text("Level shows while you listen", style = Type.bodyLarge.copy(color = Stage.hint), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            // what just happened, big enough to read from beside the stage; a note waits for Recordings
            Text(when {
                running && stillMin > 0 -> "Still clipping? $stillMin min so far"
                note != null && saved != null -> "$saved · note it later in Recordings"
                saved != null -> saved!!
                else -> if (clips == 1) "1 clip so far" else "$clips clips so far"
            }, style = Type.body.copy(fontSize = 20.sp, color = if (running && stillMin > 0) Tints.amber.ink else Stage.hint), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite })
        } }
        val clipButton: @Composable (Modifier) -> Unit = { m -> Column(
            m.clip(RoundedCornerShape(40.dp))
                .background(if (running) Stage.clip else Stage.surface)
                .border(2.dp, if (running) Stage.clip else Stage.clip.copy(alpha = if (enabled) 1f else 0.4f), RoundedCornerShape(40.dp))
                .clickable(enabled = enabled, role = Role.Button) { if (running) Director.endClip() else Director.startClip() }
                .semantics { contentDescription = if (running) "End clip" else "Start clip, ${Director.nextClipName()}" },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            if (running) {
                StageLength()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.ContentCut, null, tint = Stage.clipLabel, modifier = Modifier.size(22.dp))
                    Text("End clip", style = Type.lead.copy(color = Stage.clipLabel), maxLines = 1)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.ContentCut, null, tint = if (enabled) Stage.text else Stage.muted, modifier = Modifier.size(28.dp))
                    // the same words as Monitor: the action big, the clip's name under it
                    Text("Start clip", style = Type.body.copy(fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = if (enabled) Stage.text else Stage.muted), maxLines = 1)
                }
                Text(if (enabled) Director.nextClipName() else if (lost) "No connection to ${Director.pc.value?.name ?: "the PC"}" else if (obsClosed) "OBS is closed" else "Waiting for OBS",
                    style = Type.bodyLarge.copy(color = Stage.hint), modifier = Modifier.padding(top = 6.dp))
            }
        } }
        if (wide) {
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                info(Modifier.weight(1f).fillMaxHeight())
                clipButton(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            info(Modifier.weight(1f).fillMaxWidth())
            // at least 180 dp, and taller when large text needs it
            clipButton(Modifier.fillMaxWidth().heightIn(min = 180.dp).padding(vertical = 0.dp))
        }
        // a clip started by mistake can be thrown away here too, with the same Undo as on Monitor
        if (running) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("Cancel clip", style = Type.bodyLarge.copy(color = Stage.clipLabel, fontWeight = FontWeight.Medium),
                modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).border(1.dp, Stage.muted, RoundedCornerShape(24.dp))
                    .clickable(role = Role.Button) { Director.cancelClip() }.padding(horizontal = 22.dp).wrapContentHeight())
        }
        // for a moment already gone by: the last half minute, saved at once
        else Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ClipLastButton(ink = Stage.clipLabel, bg = Stage.surface)
        }
    }
}

/** The recording's time, big; it shrinks to fit on one line when the phone's text is set large. */
@Composable
private fun StageTime(running: Boolean, fileTimeMs: Long) {
    @Suppress("UNUSED_VARIABLE") val tick = rememberTicker()
    androidx.compose.foundation.text.BasicText(Director.tc(if (running) Director.nowFileTimeMs() else fileTimeMs),
        style = Type.timecode.copy(fontWeight = FontWeight.Normal, letterSpacing = (-2).sp, color = Stage.time, textAlign = TextAlign.Center),
        maxLines = 1, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = 72.sp),
        modifier = Modifier.fillMaxWidth())
}

/** The running clip's length on the Clip button, sized to fit like the time above. */
@Composable
private fun StageLength() {
    @Suppress("UNUSED_VARIABLE") val tick = rememberTicker()
    androidx.compose.foundation.text.BasicText(clipLength(Director.runningClipMs()),
        style = Type.timecode.copy(fontWeight = FontWeight.Medium, letterSpacing = (-2).sp, color = Stage.clipInk, textAlign = TextAlign.Center),
        maxLines = 1, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = 64.sp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
}
