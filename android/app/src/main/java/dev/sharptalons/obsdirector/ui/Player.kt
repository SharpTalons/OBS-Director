package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Forward5
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay5
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.audio.Trim
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.RepairManager
import kotlinx.coroutines.launch

/** "4:05", or "1:02:09" past an hour. */
internal fun playTime(ms: Long): String {
    val t = ms.coerceAtLeast(0) / 1000
    return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%d:%02d".format(t / 60, t % 60)
}

/** What is playing: a clip (with its recording) or an AAC file, by the player's key. */
private data class Playing(val title: String, val sub: String, val r: Recording?, val c: Clip?, val aac: String?)

private fun playingOf(all: List<Recording>, key: String): Playing {
    if (key.startsWith("aac:")) {
        val file = key.removePrefix("aac:")
        return Playing(file.substringBeforeLast('.') + ".m4a", "OBS recording, saved on this phone", null, null, file)
    }
    val r = all.firstOrNull { key.startsWith(it.file + ":") }
    val c = r?.clips?.firstOrNull { clipKey(r, it) == key }
    return if (r != null && c != null) Playing(clipTitle(r, c), "${clockAt(r, c.startMs)} · ${recordingDay(c.createdAt)}", r, c, null)
    else Playing("Playing", "", null, null, null)
}

/**
 * The player above the tabs while a clip or an AAC file plays. A compact bar: a thin progress line
 * along its top, what's playing, Play/Pause and Stop. Tapping the bar opens the full player. It
 * belongs to the app's frame, so it stays on every tab until the sound ends.
 */
@Composable
fun MiniPlayer() {
    val p by ClipPlayer.playback.collectAsState()
    var full by rememberSaveable { mutableStateOf(false) }
    if (!p.playing || !p.key.contains(':')) {
        if (full) LaunchedEffect(Unit) { full = false }
        return
    }
    val all by ClipStore.recordings.collectAsState()
    val what = playingOf(all, p.key)
    val duck = Prefs.settings.collectAsState().value.duckPct
    val span = (p.toMs - p.fromMs).coerceAtLeast(1)
    val done = (p.posMs - p.fromMs).coerceIn(0, span)
    Box(Modifier.padding(bottom = 6.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(T.raised)
            .clickable(role = Role.Button, onClickLabel = "Open the player") { full = true }) {
            // progress, edge to edge along the top
            Box(Modifier.fillMaxWidth().height(3.dp).background(T.control)) {
                Box(Modifier.fillMaxWidth(done / span.toFloat()).height(3.dp).background(T.accent))
            }
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(what.title, style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text((if (p.paused) "Paused" else "Live mix lowered $duck%") + " · ${playTime(done)} / ${playTime(span)}",
                        style = Type.small.copy(fontSize = 12.sp, color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.size(48.dp).clip(CircleShape).background(T.accent).clickable(role = Role.Button) { ClipPlayer.toggle() }
                    .semantics { contentDescription = if (p.paused) "Play" else "Pause" }, contentAlignment = Alignment.Center) {
                    Icon(if (p.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, null, tint = T.ground)
                }
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { ClipPlayer.stop() }
                    .semantics { contentDescription = "Stop" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Close, null, tint = T.text2)
                }
            }
        }
    }
    if (full) PlayerSheet(p, what, duck, onDismiss = { full = false })
}

/**
 * The full player: what's playing, its sound to see and move through (tap or drag), the time gone
 * and left, back and forward 5 s round a large Play/Pause, how the live mix is set, and for a clip
 * Edit and Share; Stop ends it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerSheet(p: ClipPlayer.State, what: Playing, duck: Int, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val span = (p.toMs - p.fromMs).coerceAtLeast(1)
    var scrub by remember(p.key) { mutableStateOf<Long?>(null) }
    val at = scrub ?: p.posMs.coerceIn(p.fromMs, p.toMs)
    val envelope = what.r?.let { r -> what.c?.let { c -> RepairManager.envelopeFor(c, Director.liveEnvelope(r.file) ?: r.envelope) } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column {
                Text(what.title, style = Type.cardTitle.copy(fontSize = 18.sp, fontWeight = FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() })
                if (what.sub.isNotEmpty()) Text(what.sub, style = Type.small.copy(fontSize = 14.sp))
            }
            SeekWave(envelope, p.fromMs, p.toMs, at, Modifier.fillMaxWidth().height(88.dp),
                onScrub = { scrub = it }, onSeek = { scrub = null; ClipPlayer.seek(it) }, title = what.title)
            Row(Modifier.fillMaxWidth()) {
                Text(playTime(at - p.fromMs), style = Type.mono.copy(fontSize = 14.sp, color = T.text2), modifier = Modifier.weight(1f))
                Text("−" + playTime(p.toMs - at), style = Type.mono.copy(fontSize = 14.sp, color = T.text2))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                PlayerIcon(Icons.Outlined.Replay5, "Back 5 seconds") { ClipPlayer.seek(maxOf(p.fromMs, p.posMs - 5000)) }
                Box(Modifier.size(72.dp).clip(CircleShape).background(T.accent).clickable(role = Role.Button) { ClipPlayer.toggle() }
                    .semantics { contentDescription = if (p.paused) "Play" else "Pause" }, contentAlignment = Alignment.Center) {
                    Icon(if (p.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, null, tint = T.ground, modifier = Modifier.size(36.dp))
                }
                PlayerIcon(Icons.Outlined.Forward5, "Forward 5 seconds") { ClipPlayer.seek(minOf(p.toMs, p.posMs + 5000)) }
            }
            Text(if (p.paused) "Paused · the live mix is back at full level" else "The live mix is lowered $duck% while this plays",
                style = Type.small.copy(fontSize = 12.sp, color = T.muted), modifier = Modifier.fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val r = what.r; val c = what.c
                if (r != null && c != null) {
                    PlayerTile("Edit", Icons.Outlined.ContentCut, Tints.neutral, Modifier.weight(1f)) {
                        onDismiss(); ClipEditing.open(r, c)
                    }
                    PlayerTile("Share", Icons.Outlined.Share, Tints.neutral, Modifier.weight(1f)) {
                        scope.launch { shareClipAudio(context, r, c) }
                    }
                } else if (what.aac != null) {
                    PlayerTile("Share", Icons.Outlined.Share, Tints.neutral, Modifier.weight(1f)) { shareAac(context, what.aac) }
                }
                PlayerTile("Stop", Icons.Outlined.Stop, Tints.rec, Modifier.weight(1f)) { ClipPlayer.stop(); onDismiss() }
            }
        }
    }
}

/**
 * The sound of what's playing, to see where you are and move: the part already played in blue, the
 * rest grey, and a white line where it is. Tap or drag to move there; the sound follows on release.
 * Without a waveform (an AAC file) it's a plain bar.
 */
@Composable
private fun SeekWave(envelope: List<Float>?, fromMs: Long, toMs: Long, atMs: Long, modifier: Modifier,
                     onScrub: (Long) -> Unit, onSeek: (Long) -> Unit, title: String) {
    val span = (toMs - fromMs).coerceAtLeast(1)
    val scrubber by rememberUpdatedState(onScrub)
    val seeker by rememberUpdatedState(onSeek)
    Canvas(
        modifier.clip(RoundedCornerShape(12.dp)).background(T.sunken)
            .semantics { contentDescription = "Position in $title"; stateDescription = "${playTime(atMs - fromMs)} of ${playTime(span)}" }
            .pointerInput(fromMs, toMs) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val w = size.width.toFloat()
                    fun msAt(x: Float) = fromMs + (x.coerceIn(0f, w) / w * span).toLong()
                    var last = msAt(down.position.x)
                    scrubber(last)
                    down.consume()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        last = msAt(ch.position.x)
                        scrubber(last)
                        ch.consume()
                    }
                    seeker(last)
                }
            },
    ) {
        val px = (atMs - fromMs) / span.toFloat() * size.width
        val env = envelope?.takeIf { it.isNotEmpty() }
        if (env == null) {
            val h = 6.dp.toPx(); val y = size.height / 2 - h / 2
            drawRect(T.control, Offset(0f, y), Size(size.width, h))
            drawRect(Tints.blue.ink, Offset(0f, y), Size(px, h))
        } else {
            val bars = (size.width / 5f).toInt().coerceAtLeast(20)
            val bw = size.width / bars
            for (k in 0 until bars) {
                val t = fromMs + span * k / bars
                val a = (env.getOrNull((t / Trim.ENVELOPE_MS).toInt()) ?: 0.08f).coerceIn(0.06f, 1f)
                val h = a * size.height * 0.82f
                val x = k * bw
                drawRect(if (x + bw / 2 <= px) Tints.blue.ink else T.waveform, Offset(x + bw * 0.2f, (size.height - h) / 2), Size(bw * 0.6f, h))
            }
        }
        drawRect(Color.White, Offset(px - 1f, 0f), Size(2f, size.height))
    }
}

@Composable
private fun PlayerIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(56.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = T.text, modifier = Modifier.size(30.dp))
    }
}

@Composable
private fun PlayerTile(label: String, icon: ImageVector, tint: Tint, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.height(72.dp).clip(RoundedCornerShape(14.dp)).background(tint.bg).clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = tint.ink, modifier = Modifier.size(22.dp))
        Text(label, style = Type.body.copy(fontSize = 14.sp, color = tint.ink, fontWeight = FontWeight.Medium), modifier = Modifier.padding(top = 6.dp))
    }
}
