package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.selection.toggleable

import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.ui.draw.alpha

import androidx.compose.ui.semantics.paneTitle

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn

import androidx.compose.ui.semantics.liveRegion

import androidx.compose.ui.semantics.LiveRegionMode

import androidx.compose.foundation.layout.wrapContentHeight

import androidx.compose.material3.rememberModalBottomSheetState

import androidx.compose.material3.ModalBottomSheet

import androidx.compose.material3.ExperimentalMaterial3Api

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import kotlin.math.roundToInt
import dev.sharptalons.obsdirector.audio.Loudness
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Prefs
import kotlinx.coroutines.delay

/** Ticks a few times a second so running timecodes update between status messages. */
@Composable
fun rememberTicker(periodMs: Long = 250): Long {
    var t by remember { mutableLongStateOf(0L) }
    LaunchedEffect(periodMs) { while (true) { delay(periodMs); t++ } }
    return t
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MonitorScreen(onOpenRecording: (String) -> Unit, onOpenStream: () -> Unit) {
    val status by Director.status.collectAsState()
    val link by Director.link.collectAsState()
    val settings by Prefs.settings.collectAsState()
    // no ticker here: only the pieces that show running time read one, so the screen isn't redrawn 4 times a second
    val lost = link == LinkState.LOST
    // the clip editor switched listening off; once it's closed and Monitor shows, it comes back on
    val editing by ClipEditing.open.collectAsState()
    LaunchedEffect(editing) {
        if (editing == null && Director.resumeListening) {
            Director.setListening(true)
            Director.toast("Listening back on")
        }
    }

    Column(Modifier.semantics { paneTitle = "Monitor" }, verticalArrangement = Arrangement.spacedBy(12.dp)) {

        // ---------------- once: what Back does here (it steps down, rather than leaving the app) ----------------
        val listeningNow by Director.listening.collectAsState()
        if (!settings.backTipSeen && listeningNow && link == LinkState.CONNECTED) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(T.raised)
                .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }
                .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 4.dp)) {
                Text(androidx.compose.ui.text.buildAnnotatedString {
                    pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Medium, color = T.text)); append("Back twice"); pop()
                    append(" stops monitoring. To disconnect or close the app, hold the mark at the top left.")
                }, style = Type.body.copy(color = T.text2), modifier = Modifier.padding(end = 10.dp))
                Text("Got it", style = Type.body.copy(fontWeight = FontWeight.Medium, color = T.accent),
                    modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { Prefs.update { it.copy(backTipSeen = true) } }.padding(horizontal = 14.dp).wrapContentHeight())
            }
        }

        // ---------------- OBS is closed: the PC app answers, so lists and videos still work ----------------
        val obsClosed by Director.obsClosed.collectAsState()
        if (obsClosed && !lost) ObsClosedNote(Director.pc.collectAsState().value?.name ?: "the PC")

        // ---------------- OBS recording: a compact row; the recording itself stays on the PC ----------------
        ObsRecordingRow(status, lost, settings.holdMs)

        // ---------------- Clipping: the job during a service, right under the recording ----------------
        // The Clip button floats at the bottom right; what it just did, and the latest clips, sit up here,
        // above Listen, so turning Listen on (meter, volume, Wi-Fi) never pushes them down.
        Section { Clipping(lost, onOpenRecording) }

        // ---------------- Listen: the switch, the level and the volume ----------------
        ListenRow(lost)

        // ---------------- Status strip: the stream, dropped frames and disk, always the same three ----------------
        // One tonal strip right under the recording, so the stream's health shows without scrolling.
        // Only a figure that needs a look takes colour (amber, or red for live); a fine one stays white.
        // Without a connection the figures are old: shown, but quiet, so nothing looks live.
        Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).height(IntrinsicSize.Min).clip(RoundedCornerShape(24.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            val quiet = T.muted
            val h = Director.diskHoursLeft(status)
            StatCell("Stream", if (status.streamActive) clipLength(status.streamDurationMs) else "Off air",
                // plain, with a calm dot: red belongs to the recording above it, so the two timers can't be mixed up
                ink = if (lost) quiet else T.text, dot = status.streamActive && !lost,
                modifier = Modifier.weight(1.3f), onClick = onOpenStream)
            StatCell("Dropped", if (status.streamActive) "${status.dropped}" else "–",
                // amber only once the last minute crosses the alert level chosen in Settings, not for any frame ever dropped
                ink = if (lost) quiet else if ((Director.droppedLastMinute(status) ?: 0) > settings.dropsPerMinute) Tints.amber.ink else T.text, modifier = Modifier.weight(1f))
            StatCell("Disk left", if (h == null) "–" else "${if (h >= 10) "%.0f".format(h) else "%.1f".format(h)} h",
                ink = if (lost) quiet else if (h != null && h < settings.diskHours) Tints.amber.ink else T.text, modifier = Modifier.weight(1f))
        }

        // the phone's own room, apart from the PC's disk above: clips and saved sound live here
        PhoneSpaceRow()

        // the stream chip opens it too, but this says so
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onOpenStream).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Stream and PC details", style = Type.body.copy(color = T.accent, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = T.accent)
        }

        LivePicture(lost)
    }
}


/** OBS is closed at the PC; its OBS Director app answers, so the booth's lists and videos still work. */
@Composable
internal fun ObsClosedNote(pc: String) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Tints.blue.bg)
        .semantics(mergeDescendants = true) { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }
        .padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("OBS is closed on $pc", style = Type.body.copy(fontWeight = FontWeight.Medium, color = Tints.blue.ink))
        Text("The OBS Director app there is answering: you can send the clip list, ask for videos and download them. " +
            "Listening and recording come back when OBS opens.", style = Type.body.copy(color = T.text2))
    }
}

/**
 * The OBS recording, small: its state, time and name (or the name OBS will give the next one),
 * and a big Stop button that acts only when held, so a stray tap can't touch the take. There is
 * no Pause; if OBS was paused at the PC, Resume shows.
 */
@Composable
private fun ObsRecordingRow(status: dev.sharptalons.obsdirector.core.Status, lost: Boolean, holdMs: Int) {
    // the running time is read here, so only this card redraws as it counts; stopped, nothing counts, so nothing ticks
    if (status.recActive && !lost) rememberTicker()
    val fileTime = if (status.recActive && !lost) Director.nowFileTimeMs() else status.fileTimeMs
    val seen by Director.statusSeen.collectAsState()
    val stoppingAt by Director.stopping.collectAsState()
    val lastStop by Director.lastStop.collectAsState()
    val lostAt by Director.lostAt.collectAsState()
    val obsClosed by Director.obsClosed.collectAsState()
    // one device at a time controls the recording; the others watch and clip
    val canControl by Director.canControl.collectAsState()
    val pcName = Director.pc.collectAsState().value?.name ?: "the PC"
    val stopping = stoppingAt > 0 && status.recActive && !lost
    val holdWords = holdWords(holdMs)
    // Recording is the normal state for a whole service: a calm card with a red outline and the red REC pill.
    // The full error-container red is kept for Stopping, the moment it matters.
    val recording = seen && status.recActive && !status.recPaused && !lost && !stopping
    val ink = if (stopping) T.onErrorContainer else null
    Section(padding = 18.dp, gap = 6.dp, color = if (stopping) T.errorContainer else T.surface,
        // the outline is drawn over the card's own background, so it shows
        modifier = if (recording) Modifier.drawWithContent {
            drawContent()
            val w = 2.dp.toPx()
            drawRoundRect(T.negative.copy(alpha = 0.55f), topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2),
                size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(28.dp.toPx() - w / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(w))
        } else Modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // Without a live link the row can't know what OBS is doing, so it says what it last saw;
            // before the first status it promises nothing.
            val (label, tint) = when {
                obsClosed && !lost -> "OBS CLOSED" to Tints.neutral
                !seen -> "Waiting" to Tints.neutral
                lost -> "Offline" to Tints.amber
                stopping -> "Stopping…" to Tints.amber
                !status.recActive -> "STOPPED" to Tints.neutral
                status.recPaused -> "PAUSED" to Tints.amber
                else -> "REC" to Tints.rec
            }
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.clip(RoundedCornerShape(12.dp)).background(tint.bg).padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (seen && (status.recActive || lost)) { Box(Modifier.size(7.dp).clip(CircleShape).background(if (status.recPaused || lost || stopping) T.warning else T.negative)); Spacer(Modifier.width(5.dp)) }
                        Text(label, style = Type.label.copy(color = tint.ink, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp))
                    }
                }
                Text(if (seen) Director.tc(fileTime) else "–:–:–", style = Type.timecode.copy(fontSize = 40.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.5).sp,
                    color = ink ?: if (seen && status.recActive && !lost) T.text else T.muted), modifier = Modifier.padding(top = 4.dp))
                val receipt = lastStop
                when {
                    obsClosed && !lost -> Text("Nothing is recorded until OBS opens on $pcName", style = Type.small, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    !seen -> Text("Waiting for OBS to say whether it is recording", style = Type.small, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    lost -> {
                        @Suppress("UNUSED_VARIABLE") val tick = rememberTicker(1000)
                        val gone = (android.os.SystemClock.elapsedRealtime() - lostAt).coerceAtLeast(0) / 1000
                        Text((if (status.recActive) "Last seen recording" else "Last seen stopped") + " · no connection to $pcName for " + (if (gone < 60) "$gone s" else "${gone / 60} min"),
                            style = Type.small.copy(color = T.warning), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    }
                    stopping -> Text("Asking OBS to stop and save ${status.file.ifBlank { "the recording" }.let { fileBase(it) }}…", style = Type.small, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    status.recActive -> {
                        // the file's short name, and the clock time it began: the same clock the clips are named by
                        Text("Started " + clockText(System.currentTimeMillis() - fileTime) + " · " + fileBase(status.file), style = Type.small.copy(color = ink ?: T.muted), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                        // the hold rule on its own line, so a long file name can't hide it
                        Text(if (canControl) "Hold Stop for $holdWords to end it" else "Another device controls the recording", style = Type.small.copy(color = ink ?: T.muted), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    receipt != null && receipt.lengthMs > 0 -> Text("Stopped at ${Director.tc(receipt.lengthMs)}" + (if (receipt.file.isNotBlank()) " · saved as ${fileBase(receipt.file)}" else " · saved on the PC"),
                        style = Type.small.copy(color = Tints.ok.ink), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    else -> Text("OBS recording · next: " + status.nextName.ifBlank { "–" }, style = Type.small, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                }
            }
            if (!canControl) {
                Icon(Icons.Outlined.Lock, "Another device controls the recording", tint = T.muted, modifier = Modifier.size(24.dp).padding(end = 0.dp))
            } else if (status.recActive) {
                // paused at the PC: the only way to carry on from here
                if (status.recPaused) TapIconButton(Icons.Outlined.PlayArrow, "Resume recording", Tints.amber.ink, enabled = !lost) { Director.recordPause(false) }
                HoldIconButton(Icons.Outlined.Stop, "Hold to stop recording", holdMs, T.negative, enabled = !lost && !stopping,
                    size = 72.dp, tint = if (stopping) T.onErrorContainer else Tints.rec.ink,
                    base = if (stopping) T.onErrorContainer.copy(alpha = 0.2f) else Tints.rec.bg) { Director.recordStop() }
            } else {
                TapIconButton(Icons.Outlined.FiberManualRecord, "Start recording", T.negative, filled = true, enabled = !lost && seen) { Director.recordStart() }
            }
        }
        // "Save sound to this phone": this recording's AAC copy comes to the phone as soon as OBS stops
        if (seen && !lost && status.recActive && status.file.isNotBlank() && dev.sharptalons.obsdirector.core.SyncManager.supported != false) {
            val syncs by dev.sharptalons.obsdirector.core.SyncManager.syncs.collectAsState()
            val marked = (syncs[status.file]?.state ?: "none") != "none"
            HorizontalDivider(color = T.rule, modifier = Modifier.padding(top = 4.dp))
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(marked, role = Role.Switch) { dev.sharptalons.obsdirector.core.SyncManager.want(status.file, it) },
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Sync, null, tint = ink ?: if (marked) T.accent else T.muted, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Save sound to this phone", style = Type.body.copy(color = ink ?: T.text))
                    Text(if (marked) "This recording, as soon as OBS stops it" else "Off for this recording · the sound stays on the PC",
                        style = Type.small.copy(color = ink ?: T.muted), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                DSwitch(marked, { on -> dev.sharptalons.obsdirector.core.SyncManager.want(status.file, on) })
            }
        }
    }
}

/** "2026-12-16 10-16-00" from "C:/Videos/2026-12-16 10-16-00.mkv": the name, without the folders or the type. */
fun fileBase(f: String): String = f.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')

/** "1 second", "1.5 seconds": how long the hold buttons want. */
fun holdWords(holdMs: Int): String {
    val t = holdMs / 1000f
    val n = if (t == t.toInt().toFloat()) t.toInt().toString() else "%.1f".format(t)
    return if (t == 1f) "1 second" else "$n seconds"
}

/** Listen, right under the recording: the switch, where the sound goes, and the level while it's on. */
@Composable
private fun ListenRow(lost: Boolean) {
    val levels by Director.levels.collectAsState()
    val listening by Director.listening.collectAsState()
    val output by Director.router.outputName.collectAsState()
    val active = listening && !lost
    Section {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LeadIcon(Icons.Outlined.Headphones)
            Column(Modifier.weight(1f)) {
                Text("Listen", style = Type.lead.copy(fontWeight = FontWeight.Medium), modifier = Modifier.semantics { heading() })
                Text(if (active) "$output · peak ${peakLabel(levels, true)}" else if (lost) "Paused until the connection is back" else "Off · switch on to hear the mix and see its level",
                    style = Type.support, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            DSwitch(listening, { Director.setListening(it) }, modifier = Modifier.semantics { contentDescription = "Listen" })
        }
        // the level and the volume show only while listening: off, the line above says so instead of a silent-looking meter,
        // and a slider for sound you can't hear has nothing to set
        if (active) {
            ObsMeter(levels, true)
            HorizontalDivider(color = T.rule, modifier = Modifier.padding(top = 4.dp))
            VolumeControls()
        }
    }
}

/** Volume and Wi-Fi, inside the Listen row while it's on: the sound you hear and how well it arrives. */
@Composable
private fun VolumeControls() {
    val settings by Prefs.settings.collectAsState()
    val latency by Director.latencyMs.collectAsState()
    @Suppress("UNUSED_VARIABLE") val tick = rememberTicker(1000)
    var vol by remember { mutableIntStateOf(settings.volumePct) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // The volume: 1–100% on a loudness scale. 50% is the mix as OBS sends it; above that the
        // app boosts it, up to 20 dB at 100%. The scale under the slider says how loud each part is.
        val boosting = vol > Loudness.AS_SENT
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Outlined.VolumeUp, null, tint = T.text2, modifier = Modifier.size(20.dp))
                Text("Volume here", style = Type.body.copy(color = T.text2), modifier = Modifier.padding(start = 10.dp).weight(1f))
                // the reset, on screen: a double tap on the slider still works, but nobody can see it
                val atSent = vol == Loudness.AS_SENT
                // at the mix as sent the scale already says so: the reset keeps its room but isn't drawn
                Text("As set in OBS", style = Type.body.copy(color = if (atSent) androidx.compose.ui.graphics.Color.Transparent else T.accent, fontWeight = FontWeight.Medium),
                    modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !atSent, role = Role.Button) { vol = Loudness.AS_SENT; Director.setVolume(vol); dev.sharptalons.obsdirector.core.Feedback.detent() }
                        .padding(horizontal = 10.dp).wrapContentHeight())
                Text(Loudness.label(vol), style = Type.mono.copy(color = if (boosting) T.warning else T.text))
            }
            Slider(
                vol.toFloat(), {
                    // it settles on 50% (the mix as OBS sends it) when dragged within a step of it,
                    // with a vibration as it gets there
                    var v = it.roundToInt()
                    if (kotlin.math.abs(v - Loudness.AS_SENT) <= 1) v = Loudness.AS_SENT
                    if (v != vol && (v == Loudness.AS_SENT || (vol - Loudness.AS_SENT) * (v - Loudness.AS_SENT) < 0)) dev.sharptalons.obsdirector.core.Feedback.detent()
                    vol = v
                    Director.setVolume(vol, save = false)
                },
                Modifier.fillMaxWidth()
                    // a double tap puts it back to the mix as OBS sends it
                    .pointerInput(Unit) {
                        var lastUp = 0L
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val up = waitForUpOrCancellation(PointerEventPass.Initial) ?: return@awaitEachGesture
                            if (up.uptimeMillis - lastUp < 320) {
                                lastUp = 0
                                vol = Loudness.AS_SENT
                                Director.setVolume(vol)
                                dev.sharptalons.obsdirector.core.Feedback.tap()
                            } else lastUp = up.uptimeMillis
                        }
                    }
                    .semantics {
                        stateDescription = Loudness.describe(vol)
                        customActions = listOf(CustomAccessibilityAction("As set in OBS") { vol = Loudness.AS_SENT; Director.setVolume(vol); true })
                    },
                valueRange = 1f..100f, onValueChangeFinished = { Director.setVolume(vol) },
                colors = SliderDefaults.colors(thumbColor = if (boosting) T.warning else T.primary, activeTrackColor = if (boosting) T.warning else T.primary,
                    inactiveTrackColor = T.secondaryContainer, activeTickColor = T.onPrimary, inactiveTickColor = T.onSecondaryContainer),
            )
            // the loudness scale: 1, 25, 50, 75 and 100% sit at the ends and quarters of the track
            Box(Modifier.fillMaxWidth().padding(horizontal = 2.dp).clearAndSetSemantics { }) {
                Loudness.marks.forEachIndexed { k, label ->
                    Text(label, style = Type.mono.copy(fontSize = 11.sp, color = if (k == 2) T.text2 else T.muted),
                        modifier = Modifier.align(androidx.compose.ui.BiasAlignment(-1f + k * 0.5f, 0f)))
                }
            }
        }
        // Nothing is louder than the phone's own media volume lets it be, so say when that is down.
        val context = androidx.compose.ui.platform.LocalContext.current
        val am = remember { context.getSystemService(android.media.AudioManager::class.java) }
        val phonePct = am?.let { it.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) * 100 / it.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1) } ?: 100
        val phoneLow = phonePct < 70
        // Shown only when it has something to say
        if (phoneLow || vol != Loudness.AS_SENT) Text(if (phoneLow) "The phone's own volume is at $phonePct%. Press volume up for more." else if (vol == Loudness.AS_SENT) "" else Loudness.describe(vol),
            style = Type.small.copy(color = if (boosting || phoneLow) T.warning else T.muted), maxLines = 2, overflow = TextOverflow.Ellipsis)
        run {
            val drops = Director.dropoutsLastMinute()
            val (text, tint) = when {
                drops == 0 && latency < 150 -> "Wi-Fi good · about $latency ms behind" to Tints.ok
                drops <= 3 -> "Wi-Fi weak · $drops dropout${if (drops == 1) "" else "s"} in the last minute" to Tints.amber
                else -> "Wi-Fi poor · audio keeps breaking up. Move closer to the router." to Tints.rec
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(tint.bg).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.Wifi, null, tint = tint.ink, modifier = Modifier.size(18.dp))
                Text(text, style = Type.body.copy(color = tint.ink), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Clips: recordings of the mix on this phone, started and ended here, whatever OBS is doing.
 * The Clip button, one line under it, and the latest clips with their Play buttons.
 */
@Composable
private fun Clipping(lost: Boolean, onOpenRecording: (String) -> Unit) {
    val recordings by ClipStore.recordings.collectAsState()
    val clipStart by Director.clipStart.collectAsState()
    val note by Director.noteFor.collectAsState()
    val saved by Director.savedMessage.collectAsState()
    val playback by dev.sharptalons.obsdirector.audio.ClipPlayer.playback.collectAsState()
    val undoable by Director.cancelUndoable.collectAsState()
    val sessionId = Director.sessionId
    val running = clipStart != null
    val nextName = if (sessionId != null) Director.nextClipName() else ""
    // The Clip button sits in this card, so nothing floats over the latest clips; once it scrolls out of view a floating
    // one takes over (see AppShell).
    DisposableEffect(Unit) { onDispose { clipButtonInView.value = false } }
    ClipButton(Modifier.fillMaxWidth().onGloballyPositioned { clipButtonInView.value = it.boundsInWindow().height > 24f }, floating = false)
    // for a moment already gone by: the last half minute, saved at once
    if (!running) ClipLastButton(Modifier.fillMaxWidth())
    val stillMin by Director.stillClipping.collectAsState()
    val obsClosedLine by Director.obsClosed.collectAsState()
    // One line about clipping, always the same height: what just happened and the one thing to do about it. Nothing
    // appears or disappears, so nothing below moves.
    var noteOpen by remember { mutableStateOf(false) }
    LaunchedEffect(note) { noteOpen = note != null }
    val session = recordings.firstOrNull { it.file == sessionId }
    val (lineText, action) = when {
        // a clip left running: says so plainly, and lets it carry on; End is the button just above
        running && stillMin > 0 -> "Still clipping? $stillMin min so far" to ("Keep going" to { Director.keepClipping() })
        running -> "$nextName started at ${session?.let { clockAt(it, clipStart ?: 0) } ?: ""}" to ("Cancel" to { Director.cancelClip() })
        // Cancel can be undone for a few seconds: the clip carries on from where it began
        undoable -> "Clip cancelled" to ("Undo" to { Director.undoCancelClip() })
        note != null -> (saved ?: "Clip saved") to ("Add note" to { noteOpen = true })
        saved != null -> saved!! to null
        lost -> "No connection to ${Director.pc.value?.name ?: "the PC"}" to null
        obsClosedLine -> "OBS is closed. Clipping comes back when OBS opens." to null
        sessionId == null -> "Waiting for OBS" to null
        else -> "Clip starts $nextName at your tap. Trim it later to take in more." to null
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(lineText, style = Type.body.copy(color = if (running && stillMin > 0) Tints.amber.ink else T.text2, fontWeight = if (running && stillMin > 0) FontWeight.Medium else FontWeight.Normal), maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
        action?.let { (label, onClick) ->
            Text(label, style = Type.body.copy(color = T.accent, fontWeight = FontWeight.Medium),
                modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClick)
                    .padding(horizontal = 12.dp).wrapContentHeight())
        }
    }
    if (noteOpen && note != null) NoteSheet(note!!.second.id) { noteOpen = false }

    // the latest clips, to play straight away (the mix is lowered while one plays)
    val duckPct = Prefs.settings.collectAsState().value.duckPct
    val latest = recordings.flatMap { r -> r.clips.map { r to it } }.sortedByDescending { it.second.createdAt }.take(6)
    if (latest.isNotEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Latest clips", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f).semantics { heading() })
            Text("See all", style = Type.body.copy(color = T.accent, fontWeight = FontWeight.Medium),
                modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { onOpenRecording("") }
                    .padding(horizontal = 12.dp).wrapContentHeight())
        }
        // Material You's carousel: the newest clip large, the next ones narrower, scrolling sideways
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            latest.forEachIndexed { i, (r, c) ->
                val key = "${r.file}:${c.id}"
                val playing = playback.playing && playback.key == key
                ClipCard(r, c, i, playing) { if (playing) dev.sharptalons.obsdirector.audio.ClipPlayer.stop() else playClip(r, c, key) }
            }
        }
        latest.firstOrNull { playback.playing && playback.key == "${it.first.file}:${it.second.id}" }?.let {
            Text("Playing · the mix is lowered ${duckPct}%", style = Type.small.copy(color = T.accent), modifier = Modifier.padding(start = 4.dp))
        }
    }
}

/** One clip in the carousel: its sound drawn small, then its number, length and first tag. Tap to play or stop. */
@Composable
private fun ClipCard(r: dev.sharptalons.obsdirector.core.Recording, c: dev.sharptalons.obsdirector.core.Clip, index: Int, playing: Boolean, onClick: () -> Unit) {
    // one hue for every clip: the newest is the large one, not a different colour
    val (bg, ink) = T.primaryContainer to T.onPrimaryContainer
    val width = when (index) { 0 -> 196.dp; 1 -> 140.dp; else -> 116.dp }
    val env = Director.liveEnvelope(r.file) ?: r.envelope
    Column(Modifier.width(width).heightIn(min = 132.dp).clip(RoundedCornerShape(28.dp)).background(if (playing) T.primary else bg)
        .clickable(role = Role.Button, onClick = onClick)
        .semantics(mergeDescendants = true) { contentDescription = (if (playing) "Stop " else "Play ") + clipTitle(r, c) + ", " + clipLength(c.lengthMs) }
        .padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
        val tone = if (playing) T.onPrimary else ink
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.Canvas(Modifier.weight(1f).height(40.dp)) {
                val bars = (size.width / 7.dp.toPx()).toInt().coerceAtLeast(6)
                val span = (c.endMs - c.startMs).coerceAtLeast(1)
                for (k in 0 until bars) {
                    val t = c.startMs + span * k / bars
                    val a = (env.getOrNull((t / dev.sharptalons.obsdirector.audio.Trim.ENVELOPE_MS).toInt()) ?: 0.3f).coerceIn(0.12f, 1f)
                    val h = a * size.height; val x = k * 7.dp.toPx()
                    drawRoundRect(tone, androidx.compose.ui.geometry.Offset(x, (size.height - h) / 2), androidx.compose.ui.geometry.Size(3.dp.toPx(), h),
                        androidx.compose.ui.geometry.CornerRadius(1.5.dp.toPx()))
                }
            }
            Icon(if (playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, null, tint = tone, modifier = Modifier.size(22.dp))
        }
        Column {
            Text(c.shortName(), style = Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = tone), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(clipLength(c.lengthMs) + (c.tags.firstOrNull()?.let { " · " + (dev.sharptalons.obsdirector.core.Tag.of(it)?.label ?: it) } ?: ""),
                style = Type.meta.copy(color = tone), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Material You's extended floating action button for clips, over Monitor above the tabs: "Clip"
 * to start one; while one runs it turns bright blue and shows its length, and a tap ends it.
 * Red is kept for the recording alone.
 */
/** "Clip that": one tap saves the last half minute (or as set) as a finished clip. */
@Composable
fun ClipLastButton(modifier: Modifier = Modifier, ink: androidx.compose.ui.graphics.Color = T.onSecondaryContainer, bg: androidx.compose.ui.graphics.Color = T.secondaryContainer) {
    val settings by Prefs.settings.collectAsState()
    val link by Director.link.collectAsState()
    val obsClosed by Director.obsClosed.collectAsState()
    rememberTicker(1000)
    val enabled = link == LinkState.CONNECTED && !obsClosed && Director.canClipLast()
    val label = "Clip that · last " + clipLength(settings.clipLastSec * 1000L)
    androidx.compose.material3.Surface(
        onClick = { Director.clipLast() }, enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp).semantics { contentDescription = "Clip that: save the last ${settings.clipLastSec} seconds now" },
        shape = RoundedCornerShape(24.dp), color = bg, contentColor = ink,
        interactionSource = rememberTapSource(),
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp).alpha(if (enabled) 1f else 0.5f), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            Icon(Icons.Outlined.Replay, null, modifier = Modifier.size(20.dp))
            Text(label, style = Type.body.copy(fontWeight = FontWeight.Medium, color = ink))
        }
    }
}

/** Whether Monitor's own Clip button is in view: the floating one shows only once it has scrolled away. */
internal val clipButtonInView = mutableStateOf(false)

@Composable
fun ClipFab(modifier: Modifier = Modifier) = ClipButton(modifier, floating = true)

@Composable
private fun ClipButton(modifier: Modifier = Modifier, floating: Boolean) {
    val clipStart by Director.clipStart.collectAsState()
    val link by Director.link.collectAsState()
    val obsClosed by Director.obsClosed.collectAsState()
    val running = clipStart != null
    if (running) rememberTicker()
    // grey while OBS is closed: there is no recording for a clip to belong to
    val enabled = link != LinkState.LOST && Director.sessionId != null && !obsClosed
    val bg = when { running -> T.primary; enabled -> T.primaryContainer; else -> T.raised }
    val ink = when { running -> T.onPrimary; enabled -> T.onPrimaryContainer; else -> T.muted }
    val length = clipLength(Director.runningClipMs())
    androidx.compose.material3.Surface(
        onClick = { if (running) Director.endClip() else Director.startClip() }, enabled = enabled || running,
        modifier = modifier.heightIn(min = 64.dp).semantics { contentDescription = if (running) "End clip, $length long" else if (obsClosed) "Start clip, OBS is closed" else "Start clip" },
        shape = RoundedCornerShape(20.dp), color = bg, contentColor = ink, shadowElevation = if (floating) 6.dp else 0.dp,
        interactionSource = rememberTapSource(),
    ) {
        Row(Modifier.padding(start = 20.dp, end = 24.dp, top = 18.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp, if (floating) Alignment.Start else Alignment.CenterHorizontally)) {
            Icon(Icons.Outlined.ContentCut, null, modifier = Modifier.size(26.dp))
            Text(if (running) "End  $length" else if (floating) "Clip" else "Start clip", style = Type.body.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = ink, fontFeatureSettings = "tnum"))
        }
    }
}

@Composable
private fun LivePicture(lost: Boolean) {
    val on by Director.video.collectAsState()
    val frames by Director.videoFrameCount.collectAsState()
    Section(padding = 0.dp, gap = 0.dp) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = !lost, role = Role.Switch) { Director.setVideo(!on) }
                .semantics { stateDescription = if (on) "On" else "Off" }.padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Live picture", style = Type.bodyLarge, modifier = Modifier.weight(1f))
            Text(if (on) "Hide" else "Off · tap to show", style = Type.support)
        }
        if (on && !lost) {
            Box(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 18.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(T.video), contentAlignment = Alignment.Center) {
                AndroidView(factory = { ctx ->
                    SurfaceView(ctx).apply {
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(h: SurfaceHolder) = Director.attachSurface(h.surface)
                            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hgt: Int) {}
                            override fun surfaceDestroyed(h: SurfaceHolder) = Director.attachSurface(null)
                        })
                    }
                }, modifier = Modifier.fillMaxSize())
                if (frames == 0L) Text("Starting the picture…", style = Type.small)
            }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoteSheet(key: String, onClose: () -> Unit) {
    var text by remember(key) { mutableStateOf("") }
    var voiceStatus by remember(key) { mutableStateOf("") }
    // Slides up over the screen, so writing a note doesn't push the Monitor around.
    ModalBottomSheet(onDismissRequest = { Director.skipNote(); onClose() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Note for this clip", style = Type.cardTitle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), modifier = Modifier.semantics { heading() })
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(text, { text = it.take(140) }, Modifier.weight(1f), placeholder = { Text("What was it? Or use the mic") },
                    singleLine = true, colors = fieldColors(), textStyle = Type.body)
                Spacer(Modifier.width(8.dp))
                VoiceButton(onText = { text = if (text.isBlank()) it else "$text $it" }, onStatus = { voiceStatus = it })
            }
            Text(voiceStatus.ifEmpty { " " }, style = Type.small, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlineButton("Skip", modifier = Modifier.weight(1f)) { Director.skipNote(); onClose() }
                PrimaryButton("Save note", modifier = Modifier.weight(1f)) { Director.saveNote(text, emptyList()); onClose() }
            }
        }
    }
}

/**
 * How much room is left on this phone, in its own box so it can't be taken for the PC's disk: a
 * phone icon, the free space in words and a bar of how full the phone is. Amber under 1 GB, red
 * under 300 MB.
 */
@Composable
private fun PhoneSpaceRow() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var space by remember { mutableStateOf(dev.sharptalons.obsdirector.core.PhoneStorage.read(context)) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); space = dev.sharptalons.obsdirector.core.PhoneStorage.read(context) } }
    if (space.totalBytes <= 0) return
    val tint = if (space.veryLow) Tints.rec else if (space.low) Tints.amber else Tints.teal
    val free = dev.sharptalons.obsdirector.core.PhoneStorage.text(space.freeBytes)
    val total = dev.sharptalons.obsdirector.core.PhoneStorage.text(space.totalBytes)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(tint.bg).padding(horizontal = 12.dp, vertical = 10.dp)
        .semantics(mergeDescendants = true) { contentDescription = "Space left on this phone: $free of $total" + if (space.low) ". Running low." else "" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.PhoneAndroid, null, tint = tint.ink, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Text("This phone", style = Type.body.copy(color = tint.ink, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
                Text("$free free of $total", style = Type.body.copy(color = tint.ink))
            }
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(T.sunken)) {
                Box(Modifier.fillMaxWidth(space.usedFraction.coerceAtLeast(0.02f)).height(6.dp).clip(CircleShape).background(tint.ink))
            }
        }
    }
}

/** One cell of Monitor's status strip: a small label over its figure, the figure coloured only when it needs a look. */
@Composable
private fun StatCell(label: String, value: String, ink: androidx.compose.ui.graphics.Color, modifier: Modifier, dot: Boolean = false, onClick: (() -> Unit)? = null) {
    Row(modifier.fillMaxHeight().background(T.surface)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = "Open Stream", onClick = onClick) else Modifier)
        .semantics(mergeDescendants = true) { }
        .padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = Type.small.copy(color = T.text2), maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (dot) { Box(Modifier.size(8.dp).clip(CircleShape).background(Tints.ok.ink)); Spacer(Modifier.width(6.dp)) }
                Text(value, style = Type.mono.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = ink), maxLines = 1, softWrap = false)
            }
        }
        if (onClick != null) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = T.text2, modifier = Modifier.size(18.dp))
    }
}
