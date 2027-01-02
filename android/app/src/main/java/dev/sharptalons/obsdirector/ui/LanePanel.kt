package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.core.Cuts
import dev.sharptalons.obsdirector.core.Layers
import dev.sharptalons.obsdirector.core.StudioEditor
import dev.sharptalons.obsdirector.core.StudioExport
import kotlin.math.log10
import kotlin.math.roundToInt

/** The first line of a lane's tools: what it is, in words ("Audio 2 · Choir · 70%", "Text 1"), and a key to let go. */
@Composable
internal fun LaneTitle(text: String, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"), maxLines = 2,
            modifier = Modifier.weight(1f).semantics { heading() })
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onDone).semantics { contentDescription = "Done" },
            contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Close, null, tint = T.text2, modifier = Modifier.size(20.dp)) }
    }
}

/** Hide or Show, the first key of a text or picture lane. */
@Composable
internal fun RowScope.HideKey(ed: StudioEditor, id: String) {
    val hidden = id in ed.project.hidden
    ToolKey(if (hidden) "Show" else "Hide", if (hidden) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff) {
        ed.edit { copy(hidden = if (hidden) this.hidden - id else this.hidden + id) }
    }
}

/** A level or a fade's length with its name and value, one drag one step. */
@Composable
private fun LaneSlider(ed: StudioEditor, name: String, shown: String, value: Float, range: ClosedFloatingPointRange<Float>, spoken: String, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (name.isNotEmpty()) Text(name, style = Type.body.copy(color = T.text2), modifier = Modifier.widthIn(min = 72.dp).padding(end = 8.dp).clearAndSetSemantics { })
        Slider(value.coerceIn(range), onChange, valueRange = range, onValueChangeFinished = { ed.commit() },
            colors = SliderDefaults.colors(thumbColor = T.primary, activeTrackColor = T.primary, inactiveTrackColor = T.raised),
            modifier = Modifier.weight(1f).semantics { contentDescription = name.ifEmpty { "Level" }; stateDescription = spoken })
        if (name.isNotEmpty()) Text(shown, style = Type.body.copy(fontFeatureSettings = "tnum"), modifier = Modifier.padding(start = 8.dp).clearAndSetSemantics { })
    }
}

/**
 * How loud lane [key] is at project time [t] in the finished video, 0..1 of full scale (more would be cut off): the
 * loudest moment of what it plays there, from the measured sound of the files ([peaks] by path, one value every 10 ms
 * from the file's [starts]), times its level and fades.
 */
internal fun levelAt(plan: List<Layers.Sound>, key: String, t: Long, peaks: (Layers.Sound) -> FloatArray?, starts: (Layers.Sound) -> Long, duck: FloatArray): Float {
    var most = 0f
    for (s in plan) {
        if (s.key != key || t < s.atMs || t >= s.atMs + s.toMs - s.fromMs) continue
        val at = ((s.fromMs + (t - s.atMs) - starts(s)) / 10).toInt()
        val list = peaks(s) ?: continue
        var v = 0f
        // as long as the eye takes to see it
        for (k in at until at + 8) v = maxOf(v, list.getOrElse(k) { 0f })
        most = maxOf(most, dev.sharptalons.obsdirector.audio.Loud.apply(v, s.gain, StudioExport.songGain(s, duck, t)))
    }
    return most
}

/** The meter: the level in decibels, green, then yellow, red where the sound would be cut off. */
@Composable
private fun Meter(level: Float) {
    fun share(v: Float) = if (v <= 0f) 0f else ((20 * log10(v) + 48) / 48).coerceIn(0f, 1f)
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(8.dp).clearAndSetSemantics { }) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(Color(0xFF111318), cornerRadius = r)
        val w = size.width * share(level)
        if (w > 0f) drawRoundRect(if (level >= 1f) MeterColors.red else if (share(level) > 0.8f) MeterColors.yellow else MeterColors.green, Offset.Zero, Size(w, size.height), r)
    }
}

/**
 * The tools of an audio lane, [key] its source or the song: its level with a live meter (or its fades), then Mute, Only
 * this, Fade, and what that sound can also do.
 */
@Composable
internal fun AudioPanel(ed: StudioEditor, ui: StudioUi, side: StudioSide, key: String, level: () -> Float, onSong: () -> Unit, songBusy: Boolean) {
    val p = ed.project
    val track = Layers.trackOf(p, key)
    val song = key == Layers.MUSIC
    val total = Cuts.total(p.parts)
    fun set(change: (dev.sharptalons.obsdirector.core.Track) -> dev.sharptalons.obsdirector.core.Track) = ed.edit { Layers.withTrack(this, key, change(Layers.trackOf(this, key))) }
    Column(Modifier.fillMaxWidth()) {
        if (ui.fading) {
            val (inMs, outMs) = Layers.fades(p, key)
            fun secs(ms: Long) = "%.1f s".format(ms / 1000.0)
            fun half(v: Float) = (v * 2).roundToInt() * 500L
            LaneSlider(ed, "Fade in", secs(inMs), inMs / 1000f, 0f..10f, secs(inMs)) { v -> ed.drag { Layers.withFades(this, key, half(v), Layers.fades(this, key).second) } }
            LaneSlider(ed, "Fade out", secs(outMs), outMs / 1000f, 0f..10f, secs(outMs)) { v -> ed.drag { Layers.withFades(this, key, Layers.fades(this, key).first, half(v)) } }
        } else {
            val percent = (track.volume * 100).roundToInt()
            LaneSlider(ed, "", "$percent%", track.volume, 0f..1.5f, "$percent per cent") { v ->
                ed.drag { Layers.withTrack(this, key, Layers.trackOf(this, key).copy(volume = (v * 20).roundToInt() / 20f)) }
            }
            Meter(level())
            if (track.volume > 1f) Text("Over 100% the loudest moments are softened, so they don't crackle.", style = Type.meta,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp))
        }
        ToolRow {
            ToolKey(if (track.mute) "Unmute" else "Mute", if (track.mute) Icons.AutoMirrored.Outlined.VolumeUp else Icons.AutoMirrored.Outlined.VolumeOff) { set { it.copy(mute = !it.mute) } }
            ToolKey("Only this", Icons.Outlined.Hearing, on = track.only, state = if (track.only) "On" else "Off") {
                val m = p.music
                // a song alone is not left quiet under nothing, as it never was
                if (song && m != null) ed.edit { copy(music = m.copy(only = !m.only, volume = if (!m.only && m.volume < 0.6f) 1f else if (m.only) 0.3f else m.volume)) }
                else set { it.copy(only = !it.only) }
            }
            ToolKey("Fade", Icons.Outlined.Contrast, on = ui.fading, state = if (ui.fading) "Open" else "Closed") { ui.fading = !ui.fading }
            val m = p.music
            if (song && m != null) {
                ToolKey("Change", Icons.Outlined.SwapHoriz, enabled = !songBusy) { onSong() }
                ToolKey("Starts at", Icons.Outlined.Schedule, enabled = m.lengthMs - total > 1000) { ui.slider = StudioSlider.MUSIC_START }
                ToolKey("Lower for speech", Icons.Outlined.GraphicEq, on = m.duck && !m.only, enabled = !m.only) { ed.edit { copy(music = m.copy(duck = !m.duck)) } }
                ToolKey("Delete", Icons.Outlined.Delete, negative = true) { ed.edit { copy(music = null) }; ui.choose(null) }
            } else {
                // only a video has a picture its sound can be unlinked from
                if (p.kind == dev.sharptalons.obsdirector.core.StudioProject.VIDEO) {
                    val free = Layers.unlinked(p, key)
                    ToolKey(if (free) "Link again" else "Unlink sound", if (free) Icons.Outlined.Link else Icons.Outlined.LinkOff) {
                        ed.edit { if (free) Layers.relink(this, key) else Layers.unlink(this, key) }
                    }
                }
                if (key.isEmpty()) ToolKey("Edit audio", Icons.Outlined.GraphicEq) { ui.pause(); side.onEditAudio() }
            }
        }
    }
}
