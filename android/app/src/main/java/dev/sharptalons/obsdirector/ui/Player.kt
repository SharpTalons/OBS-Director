package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.Canvas
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.animation.core.animateFloat
import androidx.compose.material.icons.outlined.Forward5
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay5
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Videocam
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
import dev.sharptalons.obsdirector.audio.PeaksCache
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
internal data class Playing(val title: String, val sub: String, val r: Recording?, val c: Clip?, val aac: String?)

internal fun playingOf(all: List<Recording>, key: String): Playing {
    if (key.startsWith("aac:")) {
        val file = key.removePrefix("aac:")
        return Playing(file.substringBeforeLast('.') + ".m4a", "OBS recording, saved on this phone", null, null, file)
    }
    val r = all.firstOrNull { key.startsWith(it.file + ":") }
    val c = r?.clips?.firstOrNull { clipKey(r, it) == key }
    return if (r != null && c != null) Playing(clipTitle(r, c), "${clockAt(r, c.startMs)} · ${recordingDay(c.createdAt)}", r, c, null)
    else Playing("Playing", "", null, null, null)
}

/** Asks for the full player to open as soon as the sound for a key starts (Play clip on a clip's sheet). */
object PlayerUi {
    internal val wanted = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    fun openWhenPlaying(key: String) { wanted.value = key }
}

/**
 * The player above the tabs while a clip or an AAC file plays: a floating pill with a small cookie
 * artwork, what's playing over Material You's wavy progress line, a cookie Play/Pause and Stop.
 * It rises in from the tabs when a clip starts and sinks away when the sound ends. Tapping it
 * opens the full player, whose artwork grows out of the pill's. It belongs to the app's frame, so
 * it stays on every tab until the sound ends.
 */
@Composable
fun MiniPlayer() {
    val p by ClipPlayer.playback.collectAsState()
    var full by rememberSaveable { mutableStateOf(false) }
    val on = p.playing && p.key.contains(':')
    if (!on && full) LaunchedEffect(Unit) { full = false }
    // Play clip on a clip's sheet: the full player opens once its sound starts
    val wanted by PlayerUi.wanted.collectAsState()
    val loading by ClipPlayer.loading.collectAsState()
    LaunchedEffect(wanted, loading, on, p.key) {
        val w = wanted ?: return@LaunchedEffect
        if (on && p.key == w) { full = true; PlayerUi.wanted.value = null } else if (loading != w) PlayerUi.wanted.value = null
    }
    // the last thing that played, so the pill can sink away showing it
    var shown by remember { mutableStateOf(p) }
    if (on) shown = p
    val all by ClipStore.recordings.collectAsState()
    val duck = Prefs.settings.collectAsState().value.duckPct
    AnimatedVisibility(on, enter = slideInVertically(spring(dampingRatio = 0.78f, stiffness = 380f)) { it } + fadeIn() + scaleIn(initialScale = 0.92f),
        exit = slideOutVertically { it } + fadeOut()) {
        val q = shown
        val what = playingOf(all, q.key)
        val span = (q.toMs - q.fromMs).coerceAtLeast(1)
        val done = (q.posMs - q.fromMs).coerceIn(0, span)
        val pill = RoundedCornerShape(36.dp)
        Row(Modifier.padding(bottom = 8.dp).fillMaxWidth().heightIn(min = 72.dp).shadow(10.dp, pill, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(pill).background(T.surfaceHigh)
            .clickable(role = Role.Button, onClickLabel = "Open the player") { full = true }
            .padding(start = 10.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // the artwork; it hides while the full player is open, which grows its own out of this spot
            val art by animateFloatAsState(if (full) 0f else 1f, tween(220), label = "art")
            Box(Modifier.size(52.dp).graphicsLayer { alpha = art; scaleX = 0.6f + 0.4f * art; scaleY = 0.6f + 0.4f * art }
                .clip(CookieShape(9, 0.06f)).background(T.primaryContainer), contentAlignment = Alignment.Center) {
                CookieWave(null, q.fromMs, q.toMs, q.posMs, Modifier.size(width = 30.dp, height = 22.dp), bars = 7, r = what.r, c = what.c, aac = what.aac)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(what.title, style = Type.row.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MiniWave(done / span.toFloat(), playing = !q.paused, Modifier.weight(1f).height(12.dp))
                    Text(if (q.paused) "Paused" else "${playTime(done)} / ${playTime(span)}",
                        style = Type.mono.copy(fontSize = 12.sp, color = T.text2), maxLines = 1)
                }
            }
            Box(Modifier.size(52.dp).clip(CookieShape(8, 0.06f)).background(T.primary).clickable(role = Role.Button) { ClipPlayer.toggle() }
                .semantics { contentDescription = if (q.paused) "Play" else "Pause" }, contentAlignment = Alignment.Center) {
                Icon(if (q.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, null, tint = T.onPrimary, modifier = Modifier.size(26.dp))
            }
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { ClipPlayer.stop() }
                .semantics { contentDescription = "Stop playing" }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Close, null, tint = T.text2)
            }
        }
    }
    if (full && on) PlayerSheet(p, playingOf(all, p.key), duck, onDismiss = { full = false })
}

/** The mini player's progress: the part played a small moving wave, the rest a flat line. Not a control: the pill opens the player. */
@Composable
private fun MiniWave(fraction: Float, playing: Boolean, modifier: Modifier) {
    val drift = androidx.compose.animation.core.rememberInfiniteTransition(label = "miniwave")
        .animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(1200, easing = androidx.compose.animation.core.LinearEasing)), label = "phase")
    Canvas(modifier.clearAndSetSemantics { }) {
        val phase = if (playing) drift.value else 0f
        wavyLine(fraction * size.width, phase, stroke = 3.dp.toPx(), amp = 2.dp.toPx(), wl = 12.dp.toPx(), gap = 4.dp.toPx())
    }
}

/** Material You's wavy line: a wave in the primary colour up to [px], then a flat track. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.wavyLine(px: Float, phase: Float, stroke: Float, amp: Float, wl: Float, gap: Float) {
    val mid = size.height / 2
    val round = androidx.compose.ui.graphics.StrokeCap.Round
    if (px - gap > stroke / 2) {
        val path = androidx.compose.ui.graphics.Path()
        var x = stroke / 2
        path.moveTo(x, mid + amp * kotlin.math.sin((x / wl - phase) * 2 * Math.PI).toFloat())
        while (x < px - gap) { x += 2f; path.lineTo(x, mid + amp * kotlin.math.sin((x / wl - phase) * 2 * Math.PI).toFloat()) }
        drawPath(path, T.primary, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = round))
    }
    if (px + gap < size.width - stroke / 2)
        drawLine(T.secondaryContainer, Offset(px + gap, mid), Offset(size.width - stroke / 2, mid), stroke, round)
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
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        PlayerSheetBody(p, what, duck, onDismiss)
    }
}

/** What the player sheet holds, apart from the sheet itself. */
@Composable
internal fun PlayerSheetBody(p: ClipPlayer.State, what: Playing, duck: Int, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val busy by dev.sharptalons.obsdirector.core.Busy.now.collectAsState()
    val span = (p.toMs - p.fromMs).coerceAtLeast(1)
    var scrub by remember(p.key) { mutableStateOf<Long?>(null) }
    val at = scrub ?: p.posMs.coerceIn(p.fromMs, p.toMs)
    val envelope = what.r?.let { r -> what.c?.let { c -> RepairManager.envelopeFor(c, Director.liveEnvelope(r.file) ?: r.envelope) } }
    var noting by remember(p.key) { mutableStateOf(false) }
    val all by ClipStore.recordings.collectAsState()
    // the clip as it is now, so a note saved here shows at once
    val clipNow = what.r?.let { r -> all.firstOrNull { it.file == r.file }?.clips?.firstOrNull { it.id == what.c?.id } } ?: what.c
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val r = what.r; val c = clipNow
        if (noting && r != null && c != null) {
            // the clip's note and tags, written here without leaving the player
            Text("Note and tags", style = Type.cardTitle.copy(fontSize = 20.sp), modifier = Modifier.semantics { heading() })
            NoteEditor(c.note, c.tags, all.flatMap { rec -> rec.clips.flatMap { it.tags } }.distinct(), onSave = { t, tags ->
                ClipStore.updateClip(r.file, c.copy(note = t.trim(), tags = tags))
                Director.toast("Saved")
                noting = false
            }, onCancel = { noting = false })
            return@Column
        }

        // Mini player (the sheet goes, the sound plays on above the tabs) and Stop playing, at the top as in the video player
        PlayerTop("Playing the clip's sound", onMini = onDismiss, onStop = { ClipPlayer.stop(); onDismiss() })

        // the artwork: a Material You "cookie" with the sound inside, the part played brighter
        // it grows out of the mini player's small cookie, turning as it settles
        val grow = remember(p.key) { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(p.key) { grow.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 260f)) }
        Box(Modifier.align(Alignment.CenterHorizontally).size(232.dp)
            .graphicsLayer { val k = 0.22f + 0.78f * grow.value; scaleX = k; scaleY = k; rotationZ = (1f - grow.value) * -40f; alpha = (grow.value * 2f).coerceAtMost(1f) }
            .clip(CookieShape(12, 0.045f)).background(T.primaryContainer), contentAlignment = Alignment.Center) {
            CookieWave(envelope, p.fromMs, p.toMs, at, Modifier.size(width = 156.dp, height = 96.dp), r = what.r, c = what.c, aac = what.aac)
        }

        // what's playing: its name (with its note), its first tag, and where the sound comes from
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(c?.shortName() ?: what.title, style = Type.display.copy(fontSize = 30.sp, lineHeight = 34.sp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() })
                // the title already holds the note, so this line says only where the sound comes from
                val line = listOfNotNull(if (c != null && c.audioSource == "obs" && c.repairedFile.isNotEmpty()) "OBS sound" else if (c != null) "Live sound" else null)
                    .joinToString(" · ").ifBlank { what.sub }
                if (line.isNotEmpty()) Text(line, style = Type.row.copy(color = T.text2), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (c != null && what.sub.isNotEmpty()) Text(what.sub, style = Type.meta)
            }
            c?.tags?.firstOrNull()?.let { SmallLabel(tagLabel(it), Tint(T.tertiaryContainer, T.onTertiaryContainer)) }
        }

        // where you are: Material You's wavy progress line; tap or drag it to move
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            WavyProgress(p.fromMs, p.toMs, at, playing = !p.paused && scrub == null, Modifier.fillMaxWidth().height(40.dp),
                onScrub = { scrub = it }, onSeek = { scrub = null; ClipPlayer.seek(it) }, title = what.title)
            Row(Modifier.fillMaxWidth()) {
                Text(playTime(at - p.fromMs), style = Type.monoSmall.copy(color = if (scrub != null) T.accent else T.text2), modifier = Modifier.weight(1f))
                Text(playTime(span), style = Type.monoSmall.copy(color = T.text2))
            }
        }

        // back 5 s, a large squircle Play/Pause, forward 5 s: one connected group
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TransportKey(Icons.Outlined.Replay5, "Back 5 seconds", Modifier.weight(1f), RoundedCornerShape(44.dp, 16.dp, 16.dp, 44.dp), T.secondaryContainer, T.onSecondaryContainer) {
                ClipPlayer.seek(maxOf(p.fromMs, p.posMs - 5000))
            }
            TransportKey(if (p.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, if (p.paused) "Play" else "Pause", Modifier.weight(1.5f),
                RoundedCornerShape(28.dp), T.primary, T.onPrimary, big = true) { ClipPlayer.toggle() }
            TransportKey(Icons.Outlined.Forward5, "Forward 5 seconds", Modifier.weight(1f), RoundedCornerShape(16.dp, 44.dp, 44.dp, 16.dp), T.secondaryContainer, T.onSecondaryContainer) {
                ClipPlayer.seek(minOf(p.toMs, p.posMs + 5000))
            }
        }

        // how the live mix is set, as a quiet line
        Text(if (p.paused) "Paused · the live mix is back at full level" else "Live mix lowered $duck% while this plays",
            style = Type.meta.copy(color = T.text2), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite })

        // the clip has its video on this phone: carry on watching it from this very moment
        val videos by dev.sharptalons.obsdirector.core.PhoneVideos.videos.collectAsState()
        val video = if (r != null && c != null) videos.values.firstOrNull { it.clipId == c.id } else null
        if (video != null && r != null && c != null) SheetMainButton("Switch to video", Icons.Outlined.Videocam) {
            val from = (p.posMs - c.startMs).coerceAtLeast(0).toInt()
            ClipPlayer.stop(); onDismiss()
            VideoNow.open(VideoNow.Item(video, video.obsFile.substringBeforeLast('.'), clipTitle(r, c), r, c,
                { VideoNow.close(); ClipStudioing.open(r, c) }, { VideoNow.close(); ClipEditing.open(r, c) },
                { dev.sharptalons.obsdirector.core.ShareOut.open(context, java.io.File(video.path), "video/mp4", clipTitle(r, c)) }), startMs = from)
        }

        // what you can do with the clip, the same four in both players: Edit audio, Clip to Clip Studio, Edit note, Share
        PlayerKeys(buildList {
            if (r != null && c != null) {
                add(Triple("Edit audio", Icons.Outlined.ContentCut) { onDismiss(); ClipEditing.open(r, c) })
                add(Triple("Clip to Clip Studio", Icons.Outlined.Movie) { ClipPlayer.stop(); onDismiss(); ClipStudioing.open(r, c) })
                add(Triple("Edit note", Icons.AutoMirrored.Outlined.Notes) { noting = true })
                add(Triple("Share", Icons.Outlined.Share) {
                    dev.sharptalons.obsdirector.core.Busy.launch(scope, "share:" + clipKey(r, c)) { shareClipAudio(context, r, c) }
                })
            } else if (what.aac != null) add(Triple("Share", Icons.Outlined.Share) { shareAac(context, what.aac) })
        }, sharing = r != null && c != null && "share:" + clipKey(r, c) in busy)
    }
}

/**
 * The top of both players: Mini player on the left (the sheet goes and it plays on small above the
 * tabs, as a swipe down does), what's playing in the middle, Stop playing on the right.
 */
@Composable
private fun PlayerTop(what: String, onMini: () -> Unit, onStop: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TopRound(Icons.Outlined.KeyboardArrowDown, "Mini player", onMini)
        Text(what, style = Type.meta.copy(color = T.text2), textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
        TopRound(Icons.Outlined.Close, "Stop playing", onStop)
    }
}

@Composable
private fun TopRound(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).background(T.raised).clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = T.text, modifier = Modifier.size(24.dp))
    }
}

/**
 * What you can do with what's playing, under the main button, the same in the sound player and the
 * video player: one connected group of tiles, each an icon over its name. [sharing]: Share spins.
 */
@Composable
private fun PlayerKeys(keys: List<Triple<String, ImageVector, () -> Unit>>, sharing: Boolean) {
    if (keys.isEmpty()) return
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        keys.forEachIndexed { i, (label, icon, act) ->
            val first = i == 0; val last = i == keys.lastIndex
            val shape = RoundedCornerShape(if (first) 24.dp else 6.dp, if (last) 24.dp else 6.dp, if (last) 24.dp else 6.dp, if (first) 24.dp else 6.dp)
            Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 84.dp).clip(shape).background(T.raised).clickable(role = Role.Button, onClick = act)
                .padding(horizontal = 4.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
                // Share takes a moment to cut the clip: a spinner shows it's on its way
                if (label == "Share" && sharing)
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(24.dp), color = T.text, strokeWidth = 2.dp)
                else Box(Modifier.size(40.dp).clip(CircleShape).background(T.secondaryContainer), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = T.onSecondaryContainer, modifier = Modifier.size(22.dp))
                }
                Text(label, style = Type.meta.copy(fontWeight = FontWeight.SemiBold, color = T.text, lineHeight = 15.sp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 2)
            }
        }
    }
}

/**
 * The video player, built from the sound player's own parts so switching between them is one
 * player changing its picture: the same sheet, the video where the sound has its artwork, the same
 * name and lines under it, the same wavy line, the same back 5 s / Play / forward 5 s keys, the same
 * main button (Switch to audio, where the sound has Switch to video) and the same row of keys.
 * Closing the sheet keeps it playing in the mini video player, as the sound does.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FullVideoSheet(i: VideoNow.Item) {
    ModalBottomSheet(onDismissRequest = { VideoNow.full.value = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        VideoSheetBody(i)
    }
}

/** What the video player sheet holds, apart from the sheet itself. */
@Composable
internal fun VideoSheetBody(i: VideoNow.Item) {
    val ready by VideoNow.ready.collectAsState()
    val playing by VideoNow.playing.collectAsState()
    val pos by VideoNow.pos.collectAsState()
    val dur by VideoNow.dur.collectAsState()
    val span = dur.toLong().coerceAtLeast(1)
    var scrub by remember(i.v.path) { mutableStateOf<Long?>(null) }
    val at = scrub ?: pos.toLong().coerceIn(0, span)
    var noting by remember(i.v.path) { mutableStateOf(false) }
    val all by ClipStore.recordings.collectAsState()
    val r = i.r
    // the clip as it is now, so a note saved here shows at once
    val c = r?.let { rec -> all.firstOrNull { it.file == rec.file }?.clips?.firstOrNull { it.id == i.c?.id } } ?: i.c
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (noting && r != null && c != null) {
            Text("Note and tags", style = Type.cardTitle.copy(fontSize = 20.sp), modifier = Modifier.semantics { heading() })
            NoteEditor(c.note, c.tags, all.flatMap { rec -> rec.clips.flatMap { it.tags } }.distinct(), onSave = { t, tags ->
                ClipStore.updateClip(r.file, c.copy(note = t.trim(), tags = tags))
                Director.toast("Saved")
                noting = false
            }, onCancel = { noting = false })
            return@Column
        }

        // Mini player (or swipe the sheet down): it plays on small above the tabs; Stop playing ends it
        PlayerTop("Playing the clip's video", onMini = { VideoNow.full.value = false }, onStop = { VideoNow.close() })

        // the picture, where the sound player has its artwork; a tap plays or pauses
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(28.dp)).background(Color.Black)
            .clickable(role = Role.Button, onClickLabel = if (playing) "Pause" else "Play") { VideoNow.toggle() }, contentAlignment = Alignment.Center) {
            VideoSurface(Modifier.fillMaxSize())
            if (!ready) rememberFrame(i.v.path, i.v.savedAt)?.let {
                androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            }
            if (!playing) Box(Modifier.size(64.dp).clip(CircleShape).background(Color(0xCC0A0C10)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.PlayArrow, null, tint = Color.White, modifier = Modifier.size(36.dp))
            }
        }

        // what's playing: its name, what it is, and its day, as the sound player has them
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(c?.shortName() ?: i.title, style = Type.display.copy(fontSize = 30.sp, lineHeight = 34.sp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() })
                Text(listOf("Video", when (i.v.quality) { "720" -> "720p"; "1080" -> "1080p"; else -> "Original" }).joinToString(" · "),
                    style = Type.row.copy(color = T.text2), maxLines = 1)
                Text(c?.let { recordingDay(it.createdAt) } ?: i.top, style = Type.meta)
            }
            c?.tags?.firstOrNull()?.let { SmallLabel(tagLabel(it), Tint(T.tertiaryContainer, T.onTertiaryContainer)) }
        }

        // where you are: the same wavy line as the sound's
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            WavyProgress(0, span, at, playing = playing && scrub == null, Modifier.fillMaxWidth().height(40.dp),
                onScrub = { scrub = it }, onSeek = { scrub = null; VideoNow.seek(it.toInt()) }, title = i.title)
            Row(Modifier.fillMaxWidth()) {
                Text(playTime(at), style = Type.monoSmall.copy(color = if (scrub != null) T.accent else T.text2), modifier = Modifier.weight(1f))
                Text(playTime(span), style = Type.monoSmall.copy(color = T.text2))
            }
        }

        // back 5 s, a large squircle Play/Pause, forward 5 s: the sound player's keys
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TransportKey(Icons.Outlined.Replay5, "Back 5 seconds", Modifier.weight(1f), RoundedCornerShape(44.dp, 16.dp, 16.dp, 44.dp), T.secondaryContainer, T.onSecondaryContainer) {
                VideoNow.seek(pos - 5000)
            }
            TransportKey(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (playing) "Pause" else "Play", Modifier.weight(1.5f),
                RoundedCornerShape(28.dp), T.primary, T.onPrimary, big = true) { VideoNow.toggle() }
            TransportKey(Icons.Outlined.Forward5, "Forward 5 seconds", Modifier.weight(1f), RoundedCornerShape(16.dp, 44.dp, 44.dp, 16.dp), T.secondaryContainer, T.onSecondaryContainer) {
                VideoNow.seek(pos + 5000)
            }
        }

        Text(if (playing) "Playing the video on this phone" else "Paused",
            style = Type.meta.copy(color = T.text2), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite })

        // carry on with the sound alone, from this very moment
        if (r != null && c != null) SheetMainButton("Switch to audio", Icons.Outlined.Headphones) { VideoNow.audioOnly() }

        // the same four as the sound player's: Edit audio, Clip to Clip Studio (the video), Edit note, Share (the video)
        PlayerKeys(buildList {
            if (r != null && c != null) add(Triple("Edit audio", Icons.Outlined.ContentCut, i.onEditAudio))
            add(Triple("Clip to Clip Studio", Icons.Outlined.Movie, i.onEditVideo))
            if (r != null && c != null) add(Triple("Edit note", Icons.AutoMirrored.Outlined.Notes) { noting = true })
            add(Triple("Share", Icons.Outlined.Share, i.onShare))
        }, sharing = false)
    }
}

/** One key of the player's transport group: an icon on a shaped, tinted key. */
@Composable
private fun TransportKey(icon: ImageVector, label: String, modifier: Modifier, shape: androidx.compose.ui.graphics.Shape, bg: Color, ink: Color,
                         big: Boolean = false, onClick: () -> Unit) {
    Box(modifier.height(88.dp).clip(shape).background(bg).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(if (big) 38.dp else 30.dp))
    }
}

/**
 * The sound drawn inside the player's artwork: bars, the part already played solid, the rest faint.
 * With [r] and [c] (a clip) or [aac] (an OBS recording's AAC on this phone), the bars are the real
 * sound, worked out once and kept ([PeaksCache]); until then, the rough loudness in [envelope].
 */
@Composable
internal fun CookieWave(envelope: List<Float>?, fromMs: Long, toMs: Long, atMs: Long, modifier: Modifier, bars: Int = 30,
                        r: Recording? = null, c: Clip? = null, aac: String? = null, color: Color = T.onPrimaryContainer) {
    val context = LocalContext.current
    val span = (toMs - fromMs).coerceAtLeast(1)
    // the real sound: its peaks every 10 ms, and the time the first one is at
    val real by androidx.compose.runtime.produceState<Pair<FloatArray, Long>?>(null, r?.file, c?.id, c?.repairedFile, aac, fromMs, toMs) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching {
                when {
                    r != null && c != null -> PeaksCache.forClip(context, r, c, fromMs, toMs) to fromMs
                    aac != null -> PeaksCache.peaks(context, Director.aacFile(aac), toMs) to 0L
                    else -> null
                }
            }.getOrNull()?.takeIf { it.first.any { v -> v > 0f } }
        }
    }
    val scale = remember(real) { real?.let { PeaksCache.scale(it.first) } ?: 1f }
    Canvas(modifier.clearAndSetSemantics { }) {
        val bw = size.width / bars
        for (k in 0 until bars) {
            val t = fromMs + span * k / bars
            val rl = real
            val a = if (rl != null) {
                val i0 = ((t - rl.second) / 10).toInt(); val i1 = ((fromMs + span * (k + 1) / bars - rl.second) / 10).toInt()
                var p = 0f; for (i in i0..maxOf(i0, i1 - 1)) p = maxOf(p, rl.first.getOrElse(i) { 0f })
                (p / scale).coerceIn(0.08f, 1f)
            } else (envelope?.getOrNull((t / Trim.ENVELOPE_MS).toInt()) ?: (0.35f + 0.4f * kotlin.math.abs(kotlin.math.sin(k * 0.9f)))).coerceIn(0.1f, 1f)
            val h = a * size.height
            val played = t <= atMs
            drawRoundRect(if (played) color else color.copy(alpha = 0.35f), Offset(k * bw + bw * 0.25f, (size.height - h) / 2),
                Size(bw * 0.5f, h), CornerRadius(bw * 0.25f))
        }
    }
}

/**
 * Material You's wavy progress indicator, as a seek bar: the part played is a moving wave in the
 * primary colour, the rest a flat line, with a bar for the playhead. Tap or drag to move.
 */
@Composable
private fun WavyProgress(fromMs: Long, toMs: Long, atMs: Long, playing: Boolean, modifier: Modifier,
                         onScrub: (Long) -> Unit, onSeek: (Long) -> Unit, title: String) {
    val span = (toMs - fromMs).coerceAtLeast(1)
    val scrubber by rememberUpdatedState(onScrub)
    val seeker by rememberUpdatedState(onSeek)
    // the wave drifts while it plays, and holds still when paused
    val drift = androidx.compose.animation.core.rememberInfiniteTransition(label = "wave")
        .animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1200, easing = androidx.compose.animation.core.LinearEasing)), label = "phase")
    val phase = if (playing) drift.value else 0f
    Canvas(
        modifier.semantics { contentDescription = "Position in $title"; stateDescription = "${playTime(atMs - fromMs)} of ${playTime(span)}" }
            .pointerInput(fromMs, toMs) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val w = size.width.toFloat()
                    fun msAt(x: Float) = fromMs + (x.coerceIn(0f, w) / w * span).toLong()
                    var last = msAt(down.position.x)
                    scrubber(last); down.consume()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        last = msAt(ch.position.x); scrubber(last); ch.consume()
                    }
                    seeker(last)
                }
            },
    ) {
        val mid = size.height / 2
        val px = ((atMs - fromMs) / span.toFloat() * size.width).coerceIn(0f, size.width)
        wavyLine(px, phase, stroke = 5.dp.toPx(), amp = 3.dp.toPx(), wl = 20.dp.toPx(), gap = 8.dp.toPx())
        drawRoundRect(T.primary, Offset(px - 2.dp.toPx(), mid - 14.dp.toPx()), Size(4.dp.toPx(), 28.dp.toPx()), CornerRadius(2.dp.toPx()))
    }
}

