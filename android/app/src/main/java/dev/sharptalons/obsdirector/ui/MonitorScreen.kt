package dev.sharptalons.obsdirector.ui

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Power
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.audio.Loudness
import dev.sharptalons.obsdirector.audio.Trim
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.DockAction
import dev.sharptalons.obsdirector.core.DockIn
import dev.sharptalons.obsdirector.core.Fact
import dev.sharptalons.obsdirector.core.FactsIn
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Look
import dev.sharptalons.obsdirector.core.PhoneStorage
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.SyncManager
import dev.sharptalons.obsdirector.core.dockLine
import dev.sharptalons.obsdirector.core.monitorFacts
import dev.sharptalons.obsdirector.core.stripHit
import dev.sharptalons.obsdirector.core.stripMarks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Ticks a few times a second so running timecodes update between status messages. */
@Composable
fun rememberTicker(periodMs: Long = 250): Long {
    var t by remember { mutableLongStateOf(0L) }
    LaunchedEffect(periodMs) { while (true) { delay(periodMs); t++ } }
    return t
}

/** How often Monitor's page itself has been composed: the ticking parts redraw on their own, never the page (checked in the tests). */
internal object MonitorProbe { @Volatile var pageRuns = 0 }

/** When the shared Start/End key last started a clip by a tap (uptime), so an End tapped straight after is ignored. */
internal object StartTap {
    @Volatile var at = 0L
    fun start() { Director.startClip(); at = android.os.SystemClock.uptimeMillis() }
    fun end() { if (!dev.sharptalons.obsdirector.core.endTooSoon(at, android.os.SystemClock.uptimeMillis())) { at = 0; Director.endClip() } }
}

/** The loudness of [file] from [fromMs] to [toMs] as (index of its first value, the values): the live session copies only that part. */
private fun envelopePart(file: String?, stored: List<Float>?, fromMs: Long, toMs: Long): Pair<Int, List<Float>> {
    val liveSize = file?.let { Director.liveLengthMs(it) }?.let { (it / Trim.ENVELOPE_MS).toInt() + 1 }
    val size = liveSize ?: stored?.size ?: 0
    val r = dev.sharptalons.obsdirector.core.envelopeRange(fromMs, toMs, size, Trim.ENVELOPE_MS)
    if (r.isEmpty()) return 0 to emptyList()
    val part = file?.let { Director.liveEnvelopePart(it, r) } ?: stored?.subList(r.first, minOf(r.last + 1, stored.size)).orEmpty()
    return r.first to part
}

/** How long Monitor's sound strip reaches back. */
private const val STRIP_MS = 10 * 60_000L

/**
 * Monitor: during a service, mark moments with one thumb, hear the mix, see that OBS is fine. The recording, the
 * session's sound with its clips, four facts, the latest clips, then Listen and the live picture. The clip keys live
 * in [ClipDock], pinned above the tabs by the app's frame. Each part reads its own state, so a ticking time, the
 * level or the strip redraws only itself.
 */
@Composable
fun MonitorScreen(onOpenRecording: (String) -> Unit, onOpenStream: (String) -> Unit, onConnect: () -> Unit) {
    SideEffect { MonitorProbe.pageRuns++ }
    val link by Director.link.collectAsState()
    // the clip editor switched listening off; once it's closed and Monitor shows, it comes back on
    val editing by ClipEditing.open.collectAsState()
    LaunchedEffect(editing) {
        if (editing == null && Director.resumeListening) {
            Director.setListening(true)
            Director.toast("Listening back on")
        }
    }
    if (link == LinkState.DISCONNECTED) { NotConnected(onConnect, onOpenRecording); return }
    val lost = link == LinkState.LOST
    Column(Modifier.semantics { paneTitle = "Monitor" }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TopLines(lost, onOpenRecording)
        RecordingBlock(lost, onOpenRecording)
        SoundStrip()
        // right under the strip, so the stream's health and Listen both show without scrolling
        FactsRow(lost, onOpenStream)
        LatestClips(onOpenRecording)
        SwitchesCard(lost)
    }
}

// ------------------------------------------------------------------------------------------------ slim lines

/** The back tip, OBS closed and videos asked for: one slim line each, with its one action and a ✕ where it can be put away. */
@Composable
private fun TopLines(lost: Boolean, onOpenRecording: (String) -> Unit) {
    val settings by Prefs.settings.collectAsState()
    val listening by Director.listening.collectAsState()
    val obsClosed by Director.obsClosed.collectAsState()
    val controller by Director.canSendClipList.collectAsState()
    val requests by dev.sharptalons.obsdirector.core.Booth.requests.collectAsState()
    val pcName = Director.pc.collectAsState().value?.name ?: "the PC"
    // once: what Back does here (it steps down, rather than leaving the app)
    if (!settings.backTipSeen && listening && !lost) SlimLine("Back twice stops monitoring. Hold the mark at the top left to disconnect or close the app.",
        null, null, onClose = { Prefs.update { it.copy(backTipSeen = true) } }, closeLabel = "Got it")
    // OBS is closed at the PC; its OBS Director app answers, so the booth's lists and videos still work
    if (obsClosed && !lost) SlimLine("OBS is closed on $pcName. Lists and videos still work; listening and recording come back when OBS opens.", null, null)
    if (controller && requests.isNotEmpty()) SlimLine(if (requests.size == 1) "1 video asked for" else "${requests.size} videos asked for", "Look", { onOpenRecording("") }, tint = Tints.amber)
}

@Composable
private fun SlimLine(text: String, action: String?, onAction: (() -> Unit)?, onClose: (() -> Unit)? = null, closeLabel: String = "Put away", tint: Tint = Tints.neutral) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp)).background(tint.bg)
        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.padding(start = 14.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = Type.body.copy(color = tint.ink), modifier = Modifier.weight(1f).padding(vertical = 6.dp))
        if (action != null && onAction != null) TextKey(action, tint.ink, onAction)
        if (onClose != null) Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = closeLabel, onClick = onClose)
            .semantics { contentDescription = closeLabel }, contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Close, null, tint = tint.ink, modifier = Modifier.size(20.dp)) }
    }
}

/** A text button: 48 dp tall, in [color]. */
@Composable
internal fun TextKey(label: String, color: Color = T.accent, onClick: () -> Unit) {
    Text(label, style = Type.body.copy(color = color, fontWeight = FontWeight.SemiBold),
        modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp).wrapContentHeight())
}

// ------------------------------------------------------------------------------------------------ recording

/**
 * The OBS recording, no card: its state as a pill, the time big, one line under it, and a big round Stop that acts only
 * when held, so a stray tap can't touch the take (or Start, or Resume when paused at the PC). A lock shows when another
 * device controls the recording.
 */
@Composable
private fun RecordingBlock(lost: Boolean, onOpenRecording: (String) -> Unit) {
    val status by Director.status.collectAsState()
    val settings by Prefs.settings.collectAsState()
    val seen by Director.statusSeen.collectAsState()
    val stoppingAt by Director.stopping.collectAsState()
    val obsClosed by Director.obsClosed.collectAsState()
    val canControl by Director.canControl.collectAsState()
    val stopping = stoppingAt > 0 && status.recActive && !lost
    // Without a live link the block can't know what OBS is doing, so it says what it last saw; before the first status it promises nothing.
    val (label, tint) = when {
        obsClosed && !lost -> "OBS CLOSED" to Tints.neutral
        !seen -> "Waiting" to Tints.neutral
        lost -> "Offline" to Tints.amber
        stopping -> "Stopping…" to Tints.amber
        !status.recActive -> "STOPPED" to Tints.neutral
        status.recPaused -> "PAUSED" to Tints.amber
        else -> "REC" to Tints.rec
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
            Row(Modifier.clip(RoundedCornerShape(12.dp)).background(tint.bg).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (seen && !(obsClosed && !lost) && (status.recActive || lost)) { Box(Modifier.size(7.dp).clip(CircleShape).background(if (status.recPaused || lost || stopping) T.warning else T.negative)); Spacer(Modifier.width(6.dp)) }
                Text(label, style = Type.label.copy(color = tint.ink, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp))
            }
            RecTime(seen, status.recActive && !lost && !obsClosed, status.fileTimeMs, dim = !(seen && status.recActive && !lost && !obsClosed))
            RecLine(lost, stopping, obsClosed, seen, canControl, settings.holdMs, onOpenRecording)
        }
        when {
            !canControl -> Icon(Icons.Outlined.Lock, "Another device controls the recording", tint = T.muted, modifier = Modifier.size(28.dp))
            // OBS closed: nothing is recorded, so there is nothing to stop: the key is off
            status.recActive && !obsClosed -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // paused at the PC: the only way to carry on from here
                if (status.recPaused) TapIconButton(Icons.Outlined.PlayArrow, "Resume recording", Tints.amber.ink, enabled = !lost) { Director.recordPause(false) }
                HoldIconButton(Icons.Outlined.Stop, "Hold to stop recording", settings.holdMs, T.negative, enabled = !lost && !stopping,
                    size = 88.dp, tint = Tints.rec.ink, base = Tints.rec.bg) { Director.recordStop() }
            }
            else -> Box(Modifier.size(88.dp).clip(CircleShape).background(if (!lost && seen && !obsClosed) Tints.rec.bg else T.raised)
                .clickable(enabled = !lost && seen && !obsClosed, role = Role.Button, onClickLabel = "Start recording") { Director.recordStart() }
                .semantics { contentDescription = "Start recording" }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.FiberManualRecord, null, tint = if (!lost && seen && !obsClosed) T.negative else T.muted, modifier = Modifier.size(40.dp))
            }
        }
    }
}

/** The recording's time, big and tabular; it alone ticks while OBS records. */
@Composable
private fun RecTime(seen: Boolean, running: Boolean, fileTimeMs: Long, dim: Boolean) {
    if (running) rememberTicker()
    BasicText(if (seen) Director.tc(if (running) Director.nowFileTimeMs() else fileTimeMs) else "–:–:–",
        style = Type.timecode.copy(fontWeight = FontWeight.Normal, letterSpacing = (-1).sp, color = if (dim) T.muted else T.text),
        maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = 54.sp), modifier = Modifier.fillMaxWidth())
}

/** The one line under the time: every state ObsRecordingRow had, and Open session once a recording is saved. */
@Composable
private fun RecLine(lost: Boolean, stopping: Boolean, obsClosed: Boolean, seen: Boolean, canControl: Boolean, holdMs: Int, onOpenRecording: (String) -> Unit) {
    val status by Director.status.collectAsState()
    val lastStop by Director.lastStop.collectAsState()
    val lostAt by Director.lostAt.collectAsState()
    val pcName = Director.pc.collectAsState().value?.name ?: "the PC"
    val small = Type.support.copy(color = T.text2)
    when {
        obsClosed && !lost -> Text("Nothing is recorded until OBS opens on $pcName", style = small)
        !seen -> Text("Waiting for OBS to say whether it is recording", style = small)
        lost -> {
            rememberTicker(1000)
            val gone = (android.os.SystemClock.elapsedRealtime() - lostAt).coerceAtLeast(0) / 1000
            Text((if (status.recActive) "Last seen recording" else "Last seen stopped") + " · no connection for " + (if (gone < 60) "$gone\u00A0s" else "${gone / 60}\u00A0min"),
                style = small.copy(color = T.warning))
        }
        stopping -> Text("Asking OBS to stop and save ${fileBase(status.file.ifBlank { "the recording" })}…", style = small)
        status.recActive -> Text("Started " + clockText(System.currentTimeMillis() - status.fileTimeMs) + " · " +
            (if (canControl) "hold Stop to end it" else "another device controls it"), style = small)
        lastStop != null && lastStop!!.lengthMs > 0 -> Row(verticalAlignment = Alignment.CenterVertically) {
            val r = lastStop!!
            Text("Stopped at ${Director.tc(r.lengthMs)} · " + (if (r.file.isNotBlank()) "saved as ${fileBase(r.file)}" else "saved on the PC"),
                style = small.copy(color = Tints.ok.ink), modifier = Modifier.weight(1f))
            TextKey("Open session") { onOpenRecording(r.file) }
        }
        else -> Text("OBS recording · next: " + status.nextName.ifBlank { "–" }, style = small)
    }
    // the hold rule, said once in full for screen readers
    if (status.recActive && canControl && !lost && seen) Spacer(Modifier.height(0.dp).semantics { contentDescription = "Hold Stop for ${holdWords(holdMs)} to end it" })
}

/** "2026-12-16 10-16-00" from "C:/Videos/2026-12-16 10-16-00.mkv": the name, without the folders or the type. */
fun fileBase(f: String): String = f.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')

/** "1 second", "1.5 seconds": how long the hold buttons want. */
fun holdWords(holdMs: Int): String {
    val t = holdMs / 1000f
    val n = if (t == t.toInt().toFloat()) t.toInt().toString() else "%.1f".format(t)
    return if (t == 1f) "1 second" else "$n seconds"
}

// ------------------------------------------------------------------------------------------------ sound strip

/**
 * The last ten minutes of this session's sound on this phone, its newest edge at the right; finished clips lit with
 * their number, the running clip brighter and growing. Tap a lit clip to play it. Only real sound: none yet, a flat line.
 */
@Composable
private fun SoundStrip() {
    val recordings by ClipStore.recordings.collectAsState()
    val clipStart by Director.clipStart.collectAsState()
    val playback by ClipPlayer.playback.collectAsState()
    rememberTicker(1000)
    val id = Director.sessionId
    val rec = recordings.firstOrNull { it.file == id }
    val now = id?.let { Director.liveLengthMs(it) } ?: rec?.durationMs ?: 0L
    // only the last ten minutes of loudness are read; [i0] is where they start in the session
    val (i0, env) = envelopePart(rec?.file, rec?.envelope, now - STRIP_MS, now)
    val running = clipStart?.takeIf { rec != null }
    val marks = stripMarks(rec?.clips.orEmpty(), running, now, STRIP_MS, if (running != null) Director.nextClipName().removePrefix("Clip ").toIntOrNull() ?: 0 else 0)
    val hasSound = env.isNotEmpty() && now > 0
    val current by rememberUpdatedState(marks)
    val recNow by rememberUpdatedState(rec)
    fun play(clipId: String) {
        val r = recNow ?: return
        val c = r.clips.firstOrNull { it.id == clipId } ?: return
        val key = clipKey(r, c)
        if (playback.playing && playback.key == key) ClipPlayer.stop() else playClip(r, c, key)
    }
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
        contentDescription = if (!hasSound) "Sound of the last 10 minutes: no sound yet" else "Sound of the last 10 minutes" +
            (if (marks.isEmpty()) ", no clips in it" else ", clips " + marks.joinToString(", ") { "${it.number}" + if (it.running) " running" else "" })
        customActions = marks.filter { !it.running }.map { m -> CustomAccessibilityAction("Play clip ${m.number}") { play(m.id); true } }
    }) {
        // the numbers over their clips
        Box(Modifier.fillMaxWidth().height(22.dp)) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                marks.forEach { m ->
                    val x = maxWidth * ((m.from + m.to) / 2f) - 11.dp
                    Box(Modifier.offset(x = x.coerceIn(0.dp, maxWidth - 22.dp)).size(22.dp).clip(CircleShape).background(if (m.running) T.text else T.primary),
                        contentAlignment = Alignment.Center) {
                        Text("${m.number}", style = Type.label.copy(fontSize = fixedSp(11), fontWeight = FontWeight.Bold, color = if (m.running) T.ground else T.onPrimary))
                    }
                }
            }
        }
        Canvas(Modifier.fillMaxWidth().height(52.dp).pointerInput(Unit) {
            detectTapGestures { p -> stripHit(current, p.x / size.width, 16.dp.toPx() / size.width)?.let { play(it.id) } }
        }) {
            val mid = size.height / 2
            if (!hasSound) { drawRect(T.waveform, Offset(0f, mid - 1.dp.toPx()), Size(size.width, 2.dp.toPx())); return@Canvas }
            val step = 4.dp.toPx(); val bw = 2.dp.toPx()
            val bars = (size.width / step).toInt().coerceAtLeast(1)
            val startMs = now - STRIP_MS
            marks.forEach { m ->
                drawRoundRect((if (m.running) T.primary else T.primary).copy(alpha = if (m.running) 0.32f else 0.18f),
                    Offset(m.from * size.width, 0f), Size(((m.to - m.from) * size.width).coerceAtLeast(4.dp.toPx()), size.height), CornerRadius(8.dp.toPx()))
            }
            for (k in 0 until bars) {
                val t0 = startMs + STRIP_MS * k / bars; val t1 = startMs + STRIP_MS * (k + 1) / bars
                if (t1 <= 0) continue
                var a = 0f
                var i = (t0.coerceAtLeast(0) / Trim.ENVELOPE_MS).toInt()
                val last = (t1 / Trim.ENVELOPE_MS).toInt()
                while (i <= last && i - i0 < env.size) { if (i >= i0) a = maxOf(a, env[i - i0]); i++ }
                if (t0 / Trim.ENVELOPE_MS - i0 >= env.size) continue
                val x = k * step
                val f = x / size.width
                val m = marks.firstOrNull { f >= it.from && f <= it.to }
                val h = (a.coerceIn(0.04f, 1f)) * size.height
                drawRoundRect(when { m == null -> T.waveform; m.running -> T.text; else -> T.primary }, Offset(x, mid - h / 2), Size(bw, h), CornerRadius(bw / 2))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            Text(if (hasSound) "10 min ago" else "No sound yet", style = Type.small, modifier = Modifier.weight(1f))
            if (hasSound) Text("now", style = Type.small)
        }
    }
}

// ------------------------------------------------------------------------------------------------ facts

/** Four equal quiet cells, all opening Stream and PC at their group: colour only when one needs a look. */
@Composable
private fun FactsRow(lost: Boolean, onOpen: (String) -> Unit) {
    val status by Director.status.collectAsState()
    val settings by Prefs.settings.collectAsState()
    val context = LocalContext.current
    var space by remember { mutableStateOf(PhoneStorage.read(context)) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); space = PhoneStorage.read(context) } }
    val facts = monitorFacts(FactsIn(lost, status.streamActive, status.streamDurationMs, status.dropped, Director.droppedLastMinute(status), settings.dropsPerMinute,
        Director.diskHoursLeft(status), settings.diskHours, space.freeBytes, space.totalBytes))
    // one row of four; with large text two rows of two, so no figure is cut
    val perRow = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f) 2 else 4
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        facts.chunked(perRow).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                row.forEach { f -> FactCell(f, Modifier.weight(1f)) { onOpen(f.group) } }
            }
        }
    }
}

internal fun lookInk(l: Look): Color = when (l) { Look.FINE -> T.text; Look.AMBER -> Tints.amber.ink; Look.RED -> Tints.rec.ink; Look.QUIET -> T.muted }

@Composable
private fun FactCell(f: Fact, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.fillMaxHeight().background(T.surface).clickable(role = Role.Button, onClickLabel = "Open Stream and PC", onClick = onClick)
        .semantics(mergeDescendants = true) { }.padding(horizontal = 10.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(f.label, style = Type.small.copy(color = T.text2))
        BasicText(f.value, style = Type.mono.copy(fontWeight = FontWeight.SemiBold, color = lookInk(f.look)), maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 19.sp))
        f.words?.let { Text(it, style = Type.small.copy(color = lookInk(f.look))) }
    }
}

// ------------------------------------------------------------------------------------------------ latest clips

/** The newest clips as tiles: tap the picture to play or stop, the words for Clip info; one without a note offers Add note. */
@Composable
private fun LatestClips(onOpenRecording: (String) -> Unit) {
    val recordings by ClipStore.recordings.collectAsState()
    val playback by ClipPlayer.playback.collectAsState()
    val videos by PhoneVideos.videos.collectAsState()
    val duckPct = Prefs.settings.collectAsState().value.duckPct
    val latest = remember(recordings) { recordings.flatMap { r -> r.clips.map { r to it } }.sortedByDescending { it.second.createdAt }.take(8) }
    var noteOn by rememberSaveable { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Latest clips", style = Type.lead.copy(fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f).semantics { heading() })
            TextKey("See all") { onOpenRecording("") }
        }
        if (latest.isEmpty()) Text("Clips you make show here. Tap Start clip at a good moment.", style = Type.support.copy(color = T.text2))
        else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            latest.forEach { (r, c) ->
                val key = clipKey(r, c)
                val playing = playback.playing && playback.key == key
                val video = r.obsFiles().firstNotNullOfOrNull { f -> if (r.forObsFile(f).clips.any { it.id == c.id }) videos["$f|${c.id}"] else null }
                ClipTile(r, c, playing, video?.path, onPlay = { if (playing) ClipPlayer.stop() else playClip(r, c, key) },
                    onInfo = { monitorClip.value = "${r.file}|${c.id}" }, onNote = { noteOn = "${r.file}|${c.id}" })
            }
        }
        if (latest.any { playback.playing && playback.key == clipKey(it.first, it.second) })
            Text("Live mix lowered $duckPct%", style = Type.small.copy(color = T.accent), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
    fun find(id: String?): Pair<Recording, Clip>? {
        val r = recordings.firstOrNull { it.file == id?.substringBefore('|') } ?: return null
        return r.clips.firstOrNull { it.id == id?.substringAfter('|') }?.let { r to it }
    }
    find(noteOn)?.let { (r, c) -> ClipNoteSheet(r, c) { noteOn = null } }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ClipTile(r: Recording, c: Clip, playing: Boolean, videoPath: String?, onPlay: () -> Unit, onInfo: () -> Unit, onNote: () -> Unit) {
    val (i0, env) = envelopePart(r.file, r.envelope, c.startMs, c.endMs)
    Column(Modifier.width(148.dp)) {
        Box(Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(20.dp)).background(if (playing) T.primary else Level.session.bg)
            .clickable(role = Role.Button, onClick = onPlay)
            .semantics { contentDescription = (if (playing) "Stop " else "Play ") + clipTitle(r, c) + ", " + clipLength(c.keptMs) }) {
            val frame = videoPath?.let { p ->
                produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, p) {
                    value = withContext(Dispatchers.IO) { runCatching {
                        val m = android.media.MediaMetadataRetriever()
                        try { m.setDataSource(p); m.getScaledFrameAtTime(1_000_000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 444, 252)?.asImageBitmap() } finally { m.release() }
                    }.getOrNull() }
                }.value
            }
            if (frame != null) androidx.compose.foundation.Image(frame, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Canvas(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 16.dp)) {
                val step = 5.dp.toPx(); val bw = 2.5.dp.toPx()
                val bars = (size.width / step).toInt().coerceAtLeast(4)
                val span = c.lengthMs.coerceAtLeast(1)
                val ink = if (playing) T.onPrimary else Level.session.ink
                for (k in 0 until bars) {
                    val t = c.startMs + span * k / bars
                    val a = (env.getOrNull((t / Trim.ENVELOPE_MS).toInt() - i0) ?: 0.25f).coerceIn(0.1f, 1f)
                    val h = a * size.height
                    drawRoundRect(ink, Offset(k * step, (size.height - h) / 2), Size(bw, h), CornerRadius(bw / 2))
                }
            }
            if (c.number > 0) Box(Modifier.padding(8.dp).size(24.dp).clip(CircleShape).background(T.primary), contentAlignment = Alignment.Center) {
                Text("${c.number}", style = Type.label.copy(fontSize = fixedSp(12), fontWeight = FontWeight.Bold, color = T.onPrimary))
            }
            if (playing) Icon(Icons.Outlined.Stop, null, tint = T.onPrimary, modifier = Modifier.align(Alignment.Center).size(28.dp))
            Text(clipLength(c.keptMs), style = Type.label.copy(fontWeight = FontWeight.SemiBold, color = Color.White),
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
        val tag = c.tags.firstOrNull()?.let { dev.sharptalons.obsdirector.core.Tag.of(it)?.label ?: it }
        // the words take only the height they need (one 48 dp target): a clip with a note opens Clip info; one without offers
        // Add note there, with Clip info a long press (or TalkBack's action) away
        val noNote = c.note.isBlank()
        Column(Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .combinedClickable(role = Role.Button, onClickLabel = if (noNote) "Add note to ${c.shortName()}" else "Clip info",
                onLongClickLabel = if (noNote) "Clip info" else null, onLongClick = if (noNote) onInfo else null, onClick = if (noNote) onNote else onInfo)
            .padding(top = 6.dp)) {
            if (noNote) Text("Add note", style = Type.row.copy(color = T.accent, fontWeight = FontWeight.SemiBold))
            else Text(c.note, style = Type.row.copy(fontWeight = FontWeight.SemiBold), maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(tag ?: (c.shortName() + " · " + clockText(c.createdAt)), style = Type.meta)
        }
    }
}

/** The clip Monitor opened ("file|clip id"): its Clip info shows over Monitor, the page Recordings uses; Back returns to Monitor. */
internal val monitorClip = mutableStateOf<String?>(null)

/** Clip info for the clip Monitor opened, placed by the app's frame where Monitor's page goes. */
@Composable
fun MonitorClipInfo(modifier: Modifier, onOpenRecording: (String) -> Unit) {
    val id = monitorClip.value ?: return
    val recordings by ClipStore.recordings.collectAsState()
    val playback by ClipPlayer.playback.collectAsState()
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    val r = recordings.firstOrNull { it.file == id.substringBefore('|') }
    val c = r?.clips?.firstOrNull { it.id == id.substringAfter('|') }
    if (r == null || c == null) { LaunchedEffect(id) { monitorClip.value = null }; return }
    val key = clipKey(r, c)
    Box(modifier) {
        ClipPage(r, c, playback.playing && playback.key == key,
            onPlay = { PlayerUi.openWhenPlaying(key); playClip(r, c, key) },
            onShare = { dev.sharptalons.obsdirector.core.Busy.launch(scope, "share:$key") { shareClipAudio(context, r, c) } },
            onDelete = { confirm = true },
            // its video plays where the session's videos are: Recordings, at this clip
            onPlayVideo = { monitorClip.value = null; onOpenRecording("${r.file}|${c.id}") },
            onBack = { monitorClip.value = null },
            // the editors open over this page, so it is still here when they close
            editBack = false)
    }
    if (confirm) ConfirmDelete(
        title = "Delete ${c.shortName()}?",
        body = "Its note, tags and sound go from this phone. The OBS recording on the PC isn't touched. You can undo it for a few seconds.",
        confirmLabel = "Delete clip",
        onConfirm = { if (playback.key == key) ClipPlayer.stop(); monitorClip.value = null; ClipStore.removeClip(r.file, c.id) },
        onDone = { confirm = false })
}

/** Add note from a tile: the note and tags editor used on a clip's page, in a sheet over Monitor. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClipNoteSheet(r: Recording, c: Clip, onClose: () -> Unit) {
    val all by ClipStore.recordings.collectAsState()
    val used = remember(all) { all.flatMap { rec -> rec.clips.flatMap { it.tags } }.distinct() }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Note for ${c.shortName()}", style = Type.cardTitle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold), modifier = Modifier.semantics { heading() })
            NoteEditor(c.note, c.tags, used, onSave = { text, tags ->
                // the clip just made keeps its chapter marker's note too
                if (Director.noteFor.value?.second?.id == c.id) Director.saveNote(text, tags) else ClipStore.updateClip(r.file, c.copy(note = text.trim(), tags = tags))
                onClose()
            }, onCancel = onClose)
        }
    }
}

// ------------------------------------------------------------------------------------------------ switches

/** One card of switches with hairlines: Listen (and inside it the level, volume and Wi-Fi), Live picture, and Save sound to this phone while recording. */
@Composable
private fun SwitchesCard(lost: Boolean) {
    val listening by Director.listening.collectAsState()
    val output by Director.router.outputName.collectAsState()
    val video by Director.video.collectAsState()
    val status by Director.status.collectAsState()
    val seen by Director.statusSeen.collectAsState()
    val active = listening && !lost
    Section(padding = 0.dp, gap = 0.dp) {
        SwitchLine(Icons.Outlined.Headphones, "Listen", listening, { Director.setListening(it) }) {
            when { lost && listening -> Text("Paused until the connection is back", style = Type.support.copy(color = T.text2)); active -> PeakLine(output); else -> Text("Off", style = Type.support.copy(color = T.text2)) }
        }
        // the level and the volume show only while listening: off, the line above says so instead of a silent-looking meter
        if (active) Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LiveMeter()
            VolumeControls()
        }
        HorizontalDivider(color = T.rule, modifier = Modifier.padding(horizontal = 18.dp))
        SwitchLine(Icons.Outlined.Videocam, "Live picture", video, { Director.setVideo(it) }, enabled = !lost) {
            Text(if (video && lost) "Paused until the connection is back" else if (video) "On" else "Off", style = Type.support.copy(color = T.text2))
        }
        if (video && !lost) LivePicture()
        // "Save sound to this phone": this recording's AAC copy comes to the phone as soon as OBS stops
        if (seen && !lost && status.recActive && status.file.isNotBlank() && SyncManager.supported != false) {
            val syncs by SyncManager.syncs.collectAsState()
            val marked = (syncs[status.file]?.state ?: "none") != "none"
            HorizontalDivider(color = T.rule, modifier = Modifier.padding(horizontal = 18.dp))
            SwitchLine(Icons.Outlined.Sync, "Save sound to this phone", marked, { SyncManager.want(status.file, it) }) {
                Text(if (marked) "This recording, as soon as OBS stops it" else "Off for this recording · the sound stays on the PC", style = Type.support.copy(color = T.text2))
            }
        }
    }
}

@Composable
private fun SwitchLine(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true, sub: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, tint = T.text2, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium))
            sub()
        }
        androidx.compose.material3.Switch(on, null, enabled = enabled, colors = switchColors(), thumbContent = { SwitchCheck(on) })
    }
}

/** "Phone speaker · peak −14 dB": its own small part, as the peak changes many times a second. */
@Composable
private fun PeakLine(output: String) {
    val levels by Director.levels.collectAsState()
    Text("$output · peak ${peakLabel(levels, true)}", style = Type.support.copy(color = T.text2), maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun LiveMeter() {
    val levels by Director.levels.collectAsState()
    ObsMeter(levels, true)
}

@Composable
private fun LivePicture() {
    val frames by Director.videoFrameCount.collectAsState()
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

/** Volume and Wi-Fi, inside Listen while it's on: the sound you hear and how well it arrives. */
@Composable
private fun VolumeControls() {
    val settings by Prefs.settings.collectAsState()
    val latency by Director.latencyMs.collectAsState()
    rememberTicker(1000)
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
                Text("As set in OBS", style = Type.body.copy(color = if (atSent) Color.Transparent else T.accent, fontWeight = FontWeight.Medium),
                    modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !atSent, role = Role.Button) { vol = Loudness.AS_SENT; Director.setVolume(vol); dev.sharptalons.obsdirector.core.Feedback.detent() }
                        .padding(horizontal = 10.dp).wrapContentHeight())
                Text(Loudness.label(vol), style = Type.mono.copy(color = if (boosting) T.warning else T.text))
            }
            Slider(
                vol.toFloat(), {
                    // it settles on 50% (the mix as OBS sends it) when dragged within a step of it, with a vibration as it gets there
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
                        contentDescription = "Volume here"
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
        val context = LocalContext.current
        val am = remember { context.getSystemService(android.media.AudioManager::class.java) }
        val phonePct = am?.let { it.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) * 100 / it.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1) } ?: 100
        val phoneLow = phonePct < 70
        // shown only when it has something to say
        if (phoneLow || vol != Loudness.AS_SENT) Text(if (phoneLow) "The phone's own volume is at $phonePct%. Press volume up for more." else Loudness.describe(vol),
            style = Type.small.copy(color = if (boosting || phoneLow) T.warning else T.muted))
        val drops = Director.dropoutsLastMinute()
        val (text, tint) = when {
            // no sound measured yet on this connection: nothing to say about the Wi-Fi
            latency <= 0 && drops == 0 -> "Wi-Fi –" to Tints.neutral
            drops == 0 && latency < 150 -> "Wi-Fi good · about $latency ms behind" to Tints.ok
            drops <= 3 -> "Wi-Fi weak · $drops dropout${if (drops == 1) "" else "s"} in the last minute" to Tints.amber
            else -> "Wi-Fi poor · audio keeps breaking up. Move closer to the router." to Tints.rec
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.semantics(mergeDescendants = true) { }) {
            Icon(Icons.Outlined.Wifi, null, tint = tint.ink, modifier = Modifier.size(18.dp))
            Text(text, style = Type.small.copy(color = tint.ink))
        }
    }
}

// ------------------------------------------------------------------------------------------------ clip dock

/**
 * The clip dock, pinned above the tabs on Monitor so nothing floats: one status line (with Cancel, Undo, Add note or
 * Keep going) and two keys, Start clip and "Clip that · last 30 s". While a clip runs: End and its length, across.
 */
@Composable
fun ClipDock(modifier: Modifier = Modifier) {
    val clipStart by Director.clipStart.collectAsState()
    val link by Director.link.collectAsState()
    val obsClosed by Director.obsClosed.collectAsState()
    val note by Director.noteFor.collectAsState()
    val saved by Director.savedMessage.collectAsState()
    val undoable by Director.cancelUndoable.collectAsState()
    val stillMin by Director.stillClipping.collectAsState()
    val recordings by ClipStore.recordings.collectAsState()
    val running = clipStart != null
    val sessionId = Director.sessionId
    val session = recordings.firstOrNull { it.file == sessionId }
    val line = dockLine(DockIn(running, stillMin, Director.nextClipName(), session?.let { clockAt(it, clipStart ?: 0) } ?: "",
        undoable, note != null, saved, link == LinkState.CONNECTED, link == LinkState.LOST, Director.pc.value?.name ?: "the PC", obsClosed, sessionId != null))
    // the clip the note sheet is for, kept by the sheet itself: a minute passing, or the next clip starting, never closes it
    var noteFor by remember { mutableStateOf<Pair<String, String>?>(null) }
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(T.surface)
        .padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 10.dp).semantics { paneTitle = "Clips" }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(line.text, style = Type.body.copy(color = if (line.amber) Tints.amber.ink else T.text2, fontWeight = if (line.amber) FontWeight.Medium else FontWeight.Normal),
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
            line.action?.let { a ->
                TextKey(a.label) {
                    when (a) {
                        DockAction.KEEP_GOING -> Director.keepClipping()
                        DockAction.CANCEL -> Director.cancelClip()
                        DockAction.UNDO -> Director.undoCancelClip()
                        DockAction.ADD_NOTE -> noteFor = note?.let { it.first to it.second.id }
                    }
                }
            }
        }
        Row(Modifier.padding(end = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (running) EndKey(Modifier.weight(1f))
            else {
                // with large text the two keys share the width evenly, so neither label is cut
                val big = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
                StartKey(Modifier.weight(if (big) 1f else 2f), enabled = link == LinkState.CONNECTED && sessionId != null && !obsClosed, obsClosed)
                ClipThatKey(Modifier.weight(1f))
            }
        }
    }
    noteFor?.let { (file, id) -> NoteSheet(file, id) { noteFor = null } }
}

@Composable
private fun StartKey(modifier: Modifier, enabled: Boolean, obsClosed: Boolean) {
    androidx.compose.material3.Surface(onClick = { StartTap.start() }, enabled = enabled,
        modifier = modifier.heightIn(min = 64.dp).semantics { contentDescription = if (obsClosed) "Start clip, OBS is closed" else "Start clip" },
        shape = RoundedCornerShape(20.dp), color = if (enabled) T.primaryContainer else T.primaryContainer.copy(alpha = 0.35f), contentColor = T.onPrimaryContainer, interactionSource = rememberTapSource()) {
        Row(Modifier.alpha(if (enabled) 1f else 0.45f).padding(horizontal = 12.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
            if (androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.3f) Icon(Icons.Outlined.ContentCut, null, modifier = Modifier.size(26.dp))
            Text("Start clip", style = Type.body.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = T.onPrimaryContainer), textAlign = TextAlign.Center)
        }
    }
}

/** End, across the whole dock, bright, with the clip's own running time: only this key ticks. */
@Composable
private fun EndKey(modifier: Modifier) {
    rememberTicker()
    val length = clipLength(Director.runningClipMs())
    androidx.compose.material3.Surface(onClick = { StartTap.end() }, modifier = modifier.heightIn(min = 64.dp).semantics { contentDescription = "End clip, $length long" },
        shape = RoundedCornerShape(20.dp), color = T.primary, contentColor = T.onPrimary, interactionSource = rememberTapSource()) {
        Row(Modifier.padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
            Icon(Icons.Outlined.Stop, null, modifier = Modifier.size(26.dp))
            Text("End $length", style = Type.body.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = T.onPrimary, fontFeatureSettings = "tnum"))
        }
    }
}

/** "Clip that": one tap saves the last half minute (or as set) as a finished clip. */
@Composable
private fun ClipThatKey(modifier: Modifier) {
    val settings by Prefs.settings.collectAsState()
    val link by Director.link.collectAsState()
    val obsClosed by Director.obsClosed.collectAsState()
    // only while it can't act yet does it look again each second (the session needs two seconds of sound first)
    val ready = Director.canClipLast()
    if (!ready && link == LinkState.CONNECTED) rememberTicker(1000)
    val enabled = link == LinkState.CONNECTED && !obsClosed && ready
    androidx.compose.material3.Surface(onClick = { Director.clipLast() }, enabled = enabled,
        modifier = modifier.heightIn(min = 64.dp).semantics { contentDescription = "Clip that: save the last ${settings.clipLastSec} seconds now" },
        shape = RoundedCornerShape(20.dp), color = if (enabled) T.secondaryContainer else T.secondaryContainer.copy(alpha = 0.35f), contentColor = T.onSecondaryContainer, interactionSource = rememberTapSource()) {
        Row(Modifier.alpha(if (enabled) 1f else 0.45f).padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
            if (androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.3f) Icon(Icons.Outlined.Replay, null, modifier = Modifier.size(20.dp))
            Column {
                Text("Clip that", style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = T.onSecondaryContainer))
                Text("last " + clipLength(settings.clipLastSec * 1000L).let { if (settings.clipLastSec < 60) "${settings.clipLastSec} s" else it.replace("1:00", "1 min") },
                    style = Type.small.copy(color = T.onSecondaryContainer))
            }
        }
    }
}

/** Stage mode's "Clip that · last 30 s": the same action, in Stage mode's dim colours. */
@Composable
fun ClipLastButton(modifier: Modifier = Modifier, ink: Color = T.onSecondaryContainer, bg: Color = T.secondaryContainer) {
    val settings by Prefs.settings.collectAsState()
    val link by Director.link.collectAsState()
    val obsClosed by Director.obsClosed.collectAsState()
    val ready = Director.canClipLast()
    if (!ready && link == LinkState.CONNECTED) rememberTicker(1000)
    val enabled = link == LinkState.CONNECTED && !obsClosed && ready
    androidx.compose.material3.Surface(onClick = { Director.clipLast() }, enabled = enabled,
        modifier = modifier.heightIn(min = 64.dp).semantics { contentDescription = "Clip that: save the last ${settings.clipLastSec} seconds now" },
        shape = RoundedCornerShape(32.dp), color = bg, contentColor = ink, interactionSource = rememberTapSource()) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp).alpha(if (enabled) 1f else 0.5f), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            Icon(Icons.Outlined.Replay, null, modifier = Modifier.size(20.dp))
            Text("Clip that · last " + (if (settings.clipLastSec < 60) "${settings.clipLastSec} s" else "1 min"), style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium, color = ink))
        }
    }
}

/** The note for the clip just made, from the dock's Add note: typed or said with the mic, Skip or Save. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoteSheet(file: String, key: String, onClose: () -> Unit) {
    var text by remember(key) { mutableStateOf("") }
    var voiceStatus by remember(key) { mutableStateOf("") }
    // slides up over the screen, so writing a note doesn't push the Monitor around
    // still the clip waiting for its note: Director writes the marker; else straight onto the clip
    fun pending() = Director.noteFor.value?.second?.id == key
    fun save() {
        if (pending()) Director.saveNote(text, emptyList())
        else ClipStore.recordings.value.firstOrNull { it.file == file }?.clips?.firstOrNull { it.id == key }?.let { c ->
            ClipStore.updateClip(file, c.copy(note = text.trim())); Director.toast(c.shortName() + " saved") }
    }
    fun skip() { if (pending()) Director.skipNote() }
    ModalBottomSheet(onDismissRequest = { skip(); onClose() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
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
                OutlineButton("Skip", modifier = Modifier.weight(1f)) { skip(); onClose() }
                PrimaryButton("Save note", modifier = Modifier.weight(1f)) { save(); onClose() }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------ not connected

/** Monitor while no PC is connected: the last PC with Connect again, or another; the four steps fold once a PC has been used. */
@Composable
private fun NotConnected(onConnect: () -> Unit, onOpenRecording: (String) -> Unit) {
    val settings by Prefs.settings.collectAsState()
    val error by Director.error.collectAsState()
    val used = settings.lastIp.isNotBlank()
    var steps by rememberSaveable { mutableStateOf(!used) }
    val name = settings.lastPcName.ifBlank { "PC at ${settings.lastIp}" }
    Column(Modifier.fillMaxWidth().semantics { paneTitle = "Monitor, not connected" }, horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.padding(top = 12.dp).size(150.dp).clip(CookieShape(10, 0.07f)).background(T.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.DesktopWindows, null, tint = T.onPrimaryContainer, modifier = Modifier.size(64.dp))
        }
        Text(if (used) name else "No PC yet", style = Type.display, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Text(if (used) "The last PC this phone used" else "Find the OBS PC on this Wi-Fi", style = Type.bodyLarge.copy(color = T.text2), textAlign = TextAlign.Center)
        if (used) {
            PrimaryButton("Connect again", Icons.Outlined.Power, Modifier.fillMaxWidth().padding(top = 8.dp), height = 64.dp) {
                Director.connect(dev.sharptalons.obsdirector.core.FoundPc(name, settings.lastIp, settings.lastPort, lastSeen = 0))
            }
            TonalKey("Choose another PC", Modifier.fillMaxWidth()) { onConnect() }
        } else PrimaryButton("Find PCs", Icons.Outlined.DesktopWindows, Modifier.fillMaxWidth().padding(top = 8.dp), height = 64.dp) { onConnect() }
        error?.let { Text(it, style = Type.body.copy(color = T.negative), textAlign = TextAlign.Center, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(T.surface)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClickLabel = if (steps) "Fold" else "Open") { steps = !steps }
                .semantics { stateDescription = if (steps) "Open" else "Folded" }.padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(Icons.Outlined.Info, null, tint = T.text2)
                Column(Modifier.weight(1f)) {
                    Text("First time here?", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium))
                    Text("Four steps to get connected", style = Type.support.copy(color = T.text2))
                }
                Icon(if (steps) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = T.text2)
            }
            if (steps) Column(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                HowStep("1", "Open OBS on the PC", "The OBS Director plugin has to be installed there.")
                HowStep("2", "Use the same Wi-Fi", "This phone and the PC need to be on the same network.")
                HowStep("3", "Allow this phone", "The first time, OBS asks whether to let this phone in. Click Allow on the PC.")
                HowStep("4", "Listen and mark clips", "Turn on Listen to hear the mix. Tap Start clip at a good moment, and End when it's over.")
            }
        }
        Text("Your recordings and clips are still here.", style = Type.body.copy(color = T.text2), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
        TextKey("Open Recordings") { onOpenRecording("") }
    }
}

/** A size that doesn't grow with the phone's text size: for numbers inside a fixed badge (their names are said in full). */
@Composable
internal fun fixedSp(dp: Int) = with(androidx.compose.ui.platform.LocalDensity.current) { dp.dp.toSp() }

/** A full-width tonal key, 56 dp. */
@Composable
internal fun TonalKey(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(label, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = T.onSecondaryContainer), textAlign = TextAlign.Center,
        modifier = modifier.heightIn(min = 56.dp).clip(RoundedCornerShape(28.dp)).background(T.secondaryContainer)
            .clickable(role = Role.Button, onClick = onClick).wrapContentHeight().padding(horizontal = 16.dp))
}
