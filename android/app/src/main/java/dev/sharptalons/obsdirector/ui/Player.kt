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
import androidx.compose.material.icons.automirrored.outlined.VolumeDown
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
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
import androidx.compose.ui.geometry.CornerRadius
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
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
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
 * The full player, built round the sound. From the top: what's playing; the sound itself, tall
 * enough to grab anywhere (tap or drag to move, with the time under your finger while you drag);
 * where you are in large figures, with the time left beside it; back and forward 5 s round a large
 * Play/Pause; how the live mix is set; then, in one row of pills, Edit and Share for a clip (Share
 * for an AAC file) and Stop, in red.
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
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(what.title, style = Type.cardTitle.copy(fontSize = 18.sp, fontWeight = FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() })
                if (what.sub.isNotEmpty()) Text(what.sub, style = Type.small.copy(fontSize = 14.sp))
            }

            // the sound, and where you are in it
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SeekWave(envelope, p.fromMs, p.toMs, at, scrub != null, Modifier.fillMaxWidth().height(112.dp),
                    onScrub = { scrub = it }, onSeek = { scrub = null; ClipPlayer.seek(it) }, title = what.title)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Text(playTime(at - p.fromMs), style = Type.timecode.copy(fontSize = 34.sp, color = if (scrub != null) T.accent else T.text),
                        modifier = Modifier.weight(1f).semantics { contentDescription = "${playTime(at - p.fromMs)} played" })
                    Text("−" + playTime(p.toMs - at) + " left", style = Type.mono.copy(fontSize = 14.sp, color = T.text2),
                        modifier = Modifier.padding(bottom = 6.dp))
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                PlayerIcon(Icons.Outlined.Replay5, "Back 5 seconds") { ClipPlayer.seek(maxOf(p.fromMs, p.posMs - 5000)) }
                Box(Modifier.size(72.dp).clip(CircleShape).background(T.accent).clickable(role = Role.Button) { ClipPlayer.toggle() }
                    .semantics { contentDescription = if (p.paused) "Play" else "Pause" }, contentAlignment = Alignment.Center) {
                    Icon(if (p.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, null, tint = T.ground, modifier = Modifier.size(36.dp))
                }
                PlayerIcon(Icons.Outlined.Forward5, "Forward 5 seconds") { ClipPlayer.seek(minOf(p.toMs, p.posMs + 5000)) }
            }

            // how the live mix is set, as a quiet line with its own icon
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(T.sunken).padding(horizontal = 12.dp, vertical = 10.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(if (p.paused) Icons.AutoMirrored.Outlined.VolumeUp else Icons.AutoMirrored.Outlined.VolumeDown, null, tint = T.muted, modifier = Modifier.size(20.dp))
                Text(if (p.paused) "Paused · the live mix is back at full level" else "The live mix is lowered $duck% while this plays",
                    style = Type.small.copy(fontSize = 12.sp, color = T.text2))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val r = what.r; val c = what.c
                if (r != null && c != null) {
                    PlayerPill("Edit", Icons.Outlined.ContentCut, Tints.neutral, Modifier.weight(1f)) {
                        onDismiss(); ClipEditing.open(r, c)
                    }
                    PlayerPill("Share", Icons.Outlined.Share, Tints.neutral, Modifier.weight(1f)) {
                        scope.launch { shareClipAudio(context, r, c) }
                    }
                } else if (what.aac != null) {
                    PlayerPill("Share", Icons.Outlined.Share, Tints.neutral, Modifier.weight(1f)) { shareAac(context, what.aac) }
                }
                PlayerPill("Stop", Icons.Outlined.Stop, Tints.rec, Modifier.weight(1f)) { ClipPlayer.stop(); onDismiss() }
            }
        }
    }
}

/**
 * The sound of what's playing, to see where you are and move: the part already played in blue, the
 * rest grey, and a white playhead with a knob at its foot. Tap or drag anywhere on it to move there;
 * while you drag, a bubble over the playhead shows the time, and the sound follows on release.
 * Without a waveform (an AAC file) it's a thick bar with the same playhead.
 */
@Composable
private fun SeekWave(envelope: List<Float>?, fromMs: Long, toMs: Long, atMs: Long, scrubbing: Boolean, modifier: Modifier,
                     onScrub: (Long) -> Unit, onSeek: (Long) -> Unit, title: String) {
    val span = (toMs - fromMs).coerceAtLeast(1)
    val scrubber by rememberUpdatedState(onScrub)
    val seeker by rememberUpdatedState(onSeek)
    val measurer = rememberTextMeasurer()
    val bubbleStyle = Type.mono.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = T.ground)
    Canvas(
        modifier.clip(RoundedCornerShape(14.dp)).background(T.sunken)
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
        val pad = 12.dp.toPx()
        val inner = size.width - pad * 2
        val px = pad + (atMs - fromMs) / span.toFloat() * inner
        val top = 22.dp.toPx()                // room for the time bubble
        val foot = size.height - 10.dp.toPx() // the knob's line
        val mid = (top + foot) / 2
        val env = envelope?.takeIf { it.isNotEmpty() }
        if (env == null) {
            val h = 8.dp.toPx(); val y = mid - h / 2
            drawRoundRect(T.control, Offset(pad, y), Size(inner, h), CornerRadius(h / 2))
            drawRoundRect(Tints.blue.ink, Offset(pad, y), Size(px - pad, h), CornerRadius(h / 2))
        } else {
            val bars = (inner / 5f).toInt().coerceAtLeast(20)
            val bw = inner / bars
            val room = foot - top - 6.dp.toPx()
            for (k in 0 until bars) {
                val t = fromMs + span * k / bars
                val a = (env.getOrNull((t / Trim.ENVELOPE_MS).toInt()) ?: 0.08f).coerceIn(0.06f, 1f)
                val h = a * room
                val x = pad + k * bw
                drawRoundRect(if (x + bw / 2 <= px) Tints.blue.ink else T.waveform, Offset(x + bw * 0.2f, mid - h / 2), Size(bw * 0.6f, h), CornerRadius(bw * 0.3f))
            }
        }
        // the playhead: a line, and a knob at its foot to show it can be grabbed
        drawRect(Color.White, Offset(px - 1f, top), Size(2f, foot - top))
        drawCircle(Color.White, if (scrubbing) 7.dp.toPx() else 5.dp.toPx(), Offset(px, foot))
        // while dragging, the time over the playhead
        if (scrubbing) {
            val m = measurer.measure(playTime(atMs - fromMs), bubbleStyle)
            val bw = m.size.width + 12.dp.toPx(); val bh = m.size.height + 4.dp.toPx()
            val bx = (px - bw / 2).coerceIn(0f, size.width - bw)
            drawRoundRect(Color.White, Offset(bx, 2.dp.toPx()), Size(bw, bh), CornerRadius(bh / 2))
            drawText(m, topLeft = Offset(bx + 6.dp.toPx(), 2.dp.toPx() + 2.dp.toPx()))
        }
    }
}

@Composable
private fun PlayerIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(56.dp).clip(CircleShape).background(T.raised).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = T.text, modifier = Modifier.size(28.dp))
    }
}

/** An action under the player: a 48-high pill with an icon beside its name. */
@Composable
private fun PlayerPill(label: String, icon: ImageVector, tint: Tint, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(48.dp).clip(CircleShape).background(tint.bg).clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = tint.ink, modifier = Modifier.size(20.dp))
        Text(label, style = Type.body.copy(fontSize = 14.sp, color = tint.ink, fontWeight = FontWeight.Medium), modifier = Modifier.padding(start = 8.dp))
    }
}
