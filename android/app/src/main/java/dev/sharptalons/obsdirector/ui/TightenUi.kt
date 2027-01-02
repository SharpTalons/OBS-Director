package dev.sharptalons.obsdirector.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.audio.PeaksCache
import dev.sharptalons.obsdirector.core.CaptionStore
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.Tighten
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val LISTEN_KEY = "tighten"

/** The clip page's Tighten card: cut out the quiet parts, or, once done, Undo. */
@Composable
internal fun TightenCard(r: Recording, c: Clip, onTighten: () -> Unit) {
    val done = Tighten.of(c) != null
    val big = bigText()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(T.surface).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val key: @Composable () -> Unit = {
            if (done) PagePill("Undo") { undoTighten(r.file, c.id) }
            else PagePill("Tighten", onClick = onTighten)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(T.secondaryContainer), contentAlignment = Alignment.Center) { TightenIcon() }
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                Text(if (done) "Tightened" else "Tighten", style = Type.bodyLarge.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold))
                Text(if (done) "${clipLength(Tighten.cutOutMs(c))} of quiet cut out" else "Cut out the quiet parts", style = Type.body.copy(color = T.text2))
            }
            if (!big) key()
        }
        if (big) Box(Modifier.align(Alignment.End)) { key() }
    }
}

/** |→←| */
@Composable
private fun TightenIcon() {
    val ink = T.onSecondaryContainer
    Canvas(Modifier.size(24.dp).clearAndSetSemantics { }) {
        val u = size.width / 24f
        val w = 2f * u
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(ink, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), w, androidx.compose.ui.graphics.StrokeCap.Round)
        line(2f, 4f, 2f, 20f); line(22f, 4f, 22f, 20f)
        line(5.5f, 12f, 9.5f, 12f); line(7f, 9.5f, 9.5f, 12f); line(7f, 14.5f, 9.5f, 12f)
        line(18.5f, 12f, 14.5f, 12f); line(17f, 9.5f, 14.5f, 12f); line(17f, 14.5f, 14.5f, 12f)
    }
}

/** Puts clip [clipId] of [file] back as it was before Tighten; nothing when it was cut anew since. */
internal fun undoTighten(file: String, clipId: String) {
    val c = ClipStore.recordings.value.firstOrNull { it.file == file }?.clips?.firstOrNull { it.id == clipId } ?: return
    val was = Tighten.undo(c) ?: return
    ClipPlayer.stop()
    ClipStore.updateClip(file, was)
}

/** Tightens clip [c] as [plan] says, by the same path as Edit audio's Save, and offers Undo. */
internal fun applyTighten(file: String, c: Clip, plan: Tighten.Plan) {
    ClipPlayer.stop()
    val made = Tighten.apply(c, plan)
    ClipStore.updateClip(file, made)
    Director.toast("Tightened: ${clipLength(Tighten.shorterMs(c.keptMs, made.keptMs))} of quiet cut out", action = "Undo" to { undoTighten(file, c.id) })
}

/** The words of clip [c]'s captions, as stretches of its time: Tighten never cuts into one. */
internal fun captionWords(c: Clip): List<LongRange> =
    CaptionStore.of(c.id)?.lines.orEmpty().flatMap { l -> l.words.map { it.fromMs..it.toMs } }

/** A clip's sound for Tighten: [shown] as it is drawn, [sound] with what the phone doesn't have held as loud, never cut. */
internal class TightenSound(val shown: FloatArray, val sound: Tighten.Sound)

/** Reads clip [c]'s own sound; null when it can't be. Off the main thread. */
internal suspend fun tightenSound(context: Context, r: Recording, c: Clip): TightenSound? {
    val read = runCatching { PeaksCache.readClip(context, r, c, c.startMs, c.endMs) }.getOrNull()
    if (read == null || read.none { it > 0f }) return null
    return withContext(Dispatchers.Default) {
        val held = heldSound(r, c)
        val peaks = knownPeaks(read, c.startMs, c.lengthMs, held.first, held.second)
        TightenSound(read, Tighten.Sound(c.startMs, peaks))
    }
}

/** What stretches of the clip's time the sound that is read has, and where it has holes (a Wi-Fi drop). */
private fun heldSound(r: Recording, c: Clip): Pair<List<LongRange>, List<LongRange>> {
    val all = listOf(Long.MIN_VALUE / 2..Long.MAX_VALUE / 2)
    if (c.fromOwn) return listOf(c.ownFromMs..c.ownToMs) to emptyList()
    if (c.obsCovers(c.startMs, c.endMs)) return all to emptyList()
    val holes = r.gaps.map { it.atMs..it.atMs + it.lengthMs }
    Director.savedUntilMs(r.file)?.let { return listOf(0L..it) to holes }
    val saved = r.audioSegments().map { it.startMs..it.endMs }
    // the session's sound is gone: the clip's own copy is what is read
    return (saved.ifEmpty { listOf(c.ownFromMs..c.ownToMs) }) to holes
}

/** [read] (from [startMs], [lengthMs] long) with every 10 ms outside [has] or inside [holes] as loud as can be. */
internal fun knownPeaks(read: FloatArray, startMs: Long, lengthMs: Long, has: List<LongRange>, holes: List<LongRange>): FloatArray =
    FloatArray((lengthMs / Tighten.PEAK_MS).toInt()) { i ->
        val t = startMs + i * Tighten.PEAK_MS
        if (i >= read.size || has.none { t >= it.first && t < it.last } || holes.any { t >= it.first && t < it.last }) 1f else read[i]
    }

/** The Tighten sheet: how much shorter, the sound with what goes marked, what to cut, Listen first and Tighten. */
@Composable
internal fun TightenSheet(r: Recording, c: Clip, onClose: () -> Unit) {
    val context = LocalContext.current
    var atEnds by remember { mutableStateOf(true) }
    var inMiddle by remember { mutableStateOf(true) }
    var seconds by remember { mutableFloatStateOf(Tighten.PAUSE_MS / 1000f) }
    // (false: still listening)
    val read by produceState<Pair<Boolean, TightenSound?>>(false to null, r.file, c.id, c.startMs, c.endMs, c.repairedFile) {
        value = true to tightenSound(context.applicationContext, r, c)
    }
    val (listened, sound) = read
    val minMs = (seconds * 1000).roundToInt().toLong()
    val plan by produceState<Tighten.Plan?>(null, sound, c, atEnds, inMiddle, minMs) {
        value = sound?.let { s -> withContext(Dispatchers.Default) { Tighten.plan(c, s.sound, atEnds, inMiddle, minMs, captionWords(c)) } }
    }
    val playback by ClipPlayer.playback.collectAsState()
    val hearing = playback.playing && playback.key == LISTEN_KEY
    DisposableEffect(Unit) { onDispose { if (ClipPlayer.playback.value.key == LISTEN_KEY || ClipPlayer.loading.value == LISTEN_KEY) ClipPlayer.stop() } }
    fun changed() { if (hearing) ClipPlayer.stop() }
    val p = plan
    val can = p != null && !p.nothing
    BoxSheet("Tighten", "Cuts out the quiet parts", onClose = onClose, foot = {
        val listen = BoxKey(if (hearing) "Stop" else "Listen first", if (hearing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, enabled = can || hearing) {
            if (hearing) ClipPlayer.stop() else p?.let { playClip(r, it.made, LISTEN_KEY) }
        }
        val go = BoxKey("Tighten", enabled = can) { p?.let { applyTighten(r.file, c, it) }; onClose() }
        if (bigText()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { SheetKey(listen, false, Modifier.fillMaxWidth()); SheetKey(go, true, Modifier.fillMaxWidth()) }
        else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { SheetKey(listen, false, Modifier.weight(1f)); SheetKey(go, true, Modifier.weight(1f)) }
    }) {
        TightenBody(c, listened, sound?.shown, p, atEnds, inMiddle, seconds,
            onEnds = { changed(); atEnds = it }, onMiddle = { changed(); inMiddle = it }, onSeconds = { changed(); seconds = it })
    }
}

/** A key of the Tighten sheet: two side by side, the main one filled. */
@Composable
private fun SheetKey(k: BoxKey, main: Boolean, modifier: Modifier) {
    val bg = if (!k.enabled) T.raised else if (main) T.primary else T.secondaryContainer
    val ink = if (!k.enabled) T.muted else if (main) T.onPrimary else T.onSecondaryContainer
    Row(modifier.heightIn(min = 56.dp).clip(RoundedCornerShape(28.dp)).background(bg)
        .clickable(enabled = k.enabled, role = Role.Button, onClick = k.onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        if (k.icon != null) Icon(k.icon, null, tint = ink, modifier = Modifier.size(22.dp))
        Text(k.label, style = Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = ink))
    }
}

/** The sheet's middle, also for the pictures of it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TightenBody(c: Clip, listened: Boolean, peaks: FloatArray?, plan: Tighten.Plan?, atEnds: Boolean, inMiddle: Boolean, seconds: Float,
                         onEnds: (Boolean) -> Unit, onMiddle: (Boolean) -> Unit, onSeconds: (Float) -> Unit) {
    if (!listened || peaks != null && plan == null) {
        Text("Listening for quiet parts…", style = Type.bodyLarge.copy(color = T.text2),
            modifier = Modifier.padding(vertical = 24.dp).semantics { liveRegion = LiveRegionMode.Polite })
        return
    }
    if (peaks == null || plan == null) {
        Text("No quiet parts to cut", style = Type.bodyLarge, modifier = Modifier.padding(vertical = 24.dp).semantics { liveRegion = LiveRegionMode.Polite })
        return
    }
    if (plan.unclear) {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("No clear pauses found", style = Type.display.copy(fontSize = 22.sp, lineHeight = 30.sp))
            Text("The quietest part is almost as loud as the voice, so a cut could take the end of a word. Nothing is cut.",
                style = Type.bodyLarge.copy(color = T.text2))
        }
        Box(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(20.dp)).background(SoundGround).padding(14.dp)) {
            TightenWave(peaks, c.startMs, c.lengthMs, emptyList())
        }
        return
    }
    val before = c.keptMs
    val after = plan.made.keptMs
    FlowRow(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        if (plan.nothing) Text("No quiet parts to cut", style = Type.display.copy(fontSize = 22.sp, lineHeight = 40.sp))
        else {
            Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "From ${clipLength(before)} to ${clipLength(after)}" },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                val big = Type.display.copy(fontSize = 30.sp, lineHeight = 40.sp, fontFeatureSettings = "tnum")
                Text(clipLength(before), style = big, modifier = Modifier.clearAndSetSemantics { })
                Text("→", style = big.copy(color = T.muted), modifier = Modifier.clearAndSetSemantics { })
                Text(clipLength(after), style = big.copy(color = T.positive, fontWeight = FontWeight.SemiBold), modifier = Modifier.clearAndSetSemantics { })
            }
            // by the seconds shown, so the three figures agree
            Text("${clipLength(Tighten.shorterMs(before, after))} shorter", style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"))
        }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(SoundGround).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TightenWave(peaks, c.startMs, c.lengthMs, plan.gone)
        Row(Modifier.semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(14.dp, 10.dp).clip(RoundedCornerShape(3.dp)).background(T.warning))
            Text("Quiet parts that go", style = Type.body.copy(color = T.warning))
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SwitchCard("Start and end", "${clipLength(plan.endsMs + 500)} of quiet".takeIf { atEnds }, atEnds, onEnds)
        SwitchCard("Pauses in the middle", "${plan.pauses} ${if (plan.pauses == 1) "pause" else "pauses"} · ${clipLength(plan.pausesMs + 500)} in all".takeIf { inMiddle },
            inMiddle, onMiddle)
        val words = "%.1f s".format(java.util.Locale.ROOT, seconds)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(T.surfaceHigh).padding(horizontal = 16.dp, vertical = 10.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Cut pauses longer than", style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
                Text(words, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = T.primary, fontFeatureSettings = "tnum"))
            }
            Slider(seconds, { onSeconds((it * 10).roundToInt() / 10f) }, enabled = inMiddle, valueRange = 0.5f..5f,
                colors = SliderDefaults.colors(thumbColor = T.primary, activeTrackColor = T.primary, inactiveTrackColor = T.secondaryContainer),
                modifier = Modifier.fillMaxWidth().testTag("tightenSlider").semantics { contentDescription = "Cut pauses longer than"; stateDescription = words })
        }
    }
}

/** A switch with its name and what it takes; the line keeps its room while off, so nothing moves. */
@Composable
private fun SwitchCard(title: String, line: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(T.surfaceHigh).toggleable(on, role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
            Text(line ?: "Left as they are", style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"))
        }
        Switch(on, null, colors = switchColors(), thumbContent = { SwitchCheck(on) })
    }
}

/** The clip's sound, with the stretches that go greyed and marked in amber. */
@Composable
private fun TightenWave(peaks: FloatArray, startMs: Long, lengthMs: Long, gone: List<dev.sharptalons.obsdirector.core.Skip>) {
    val ink = T.primary
    Box(Modifier.fillMaxWidth().height(72.dp).clearAndSetSemantics { }) {
        val buckets = remember(peaks) { HashMap<Int, FloatArray>(2) }
        Canvas(Modifier.fillMaxWidth().height(72.dp)) {
            val m = barMeasure(density)
            val n = m.count(size.width)
            if (n <= 0 || lengthMs <= 0) return@Canvas
            val b = buckets.getOrPut(n) { bucketPeaks(peaks, n) }
            val top = (b.maxOrNull() ?: 0f).takeIf { it > 0f } ?: 1f
            val left = m.left(size.width, n)
            val spans = gone.map { (it.fromMs - startMs).toFloat() / lengthMs * size.width to (it.toMs - startMs).toFloat() / lengthMs * size.width }
            for ((a, z) in spans) {
                val w = maxOf(z - a, 4.dp.toPx())
                drawRoundRect(T.control, Offset(a, 0f), Size(w, size.height), CornerRadius(5.dp.toPx()))
                drawRoundRect(T.warning, Offset(a, 0f), Size(w, 4.dp.toPx()), CornerRadius(2.dp.toPx()))
            }
            for (k in 0 until n) {
                val x = left + k * m.pitch
                val out = spans.any { x + m.width / 2 in it.first..it.second }
                if (b[k] >= 0f) soundBar(x, size.height / 2, if (out) m.width else (b[k] / top).coerceIn(0.06f, 1f) * (size.height - 8.dp.toPx()), m.width, if (out) T.muted else ink)
            }
        }
    }
}
