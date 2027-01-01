package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/*
 * The two chips pinned at the left of Recordings' chip row: "Playing", which goes to what plays, and "Queue".
 */

/** What plays and where the list has it: a session's sound ([clip] null) or a clip's row; [name] is said with the key. */
internal data class PlayingAt(val session: String?, val clip: String?, val name: String)

/**
 * Where the list has what the player's [key] plays, or (with no sound playing) the clip of the open video, [video] ("entry:clip
 * id"). Null when it isn't in the list any more: then there is no key.
 */
internal fun playingAt(key: String?, video: String?, sessions: List<ListSession>, loose: List<ListClip>): PlayingAt? {
    val k = key ?: video ?: return null
    sessions.firstOrNull { soundKey(it) == k }?.let { return PlayingAt(it.id, null, it.title) }
    for (s in sessions) s.clips.firstOrNull { clipKey(it.r, it.c) == k }?.let { return PlayingAt(s.id, it.id, it.c.shortName()) }
    return loose.firstOrNull { clipKey(it.r, it.c) == k }?.let { PlayingAt(null, it.id, it.c.shortName()) }
}

/** Three bars that move while it sounds, and stand still when paused or with animations off. */
@Composable
private fun Bars(moving: Boolean, color: Color) {
    val phase = if (moving) rememberInfiniteTransition(label = "bars").animateFloat(0f, 1f,
        infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "bars") else null
    Box(Modifier.size(16.dp).testTag(if (moving) "bars-moving" else "bars-still").drawBehind {
        val w = size.width / 5
        // read while drawing only, so the chip isn't composed again at each frame
        val p = phase?.value ?: 0f
        for (i in 0..2) {
            val wave = if (phase == null) floatArrayOf(0.55f, 0.9f, 0.7f)[i]
                else 0.35f + 0.65f * kotlin.math.abs(kotlin.math.sin((p + i * 0.33f) * Math.PI)).toFloat()
            val h = size.height * wave
            drawRoundRect(color, Offset(i * 2 * w, size.height - h), Size(w, h), CornerRadius(w / 3))
        }
    })
}

@Composable
internal fun PlayingChip(name: String, paused: Boolean, onClick: () -> Unit) {
    val moving = !paused && !reduceMotion()
    Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick)
        .semantics(mergeDescendants = true) { contentDescription = "Go to what is playing, $name" }, contentAlignment = Alignment.Center) {
        Row(Modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(8.dp)).background(T.primary).padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Bars(moving, T.onPrimary)
            Text("Playing", style = Type.label.copy(color = T.onPrimary, fontWeight = FontWeight.Bold), maxLines = 1,
                modifier = Modifier.clearAndSetSemantics { })
        }
    }
}

/** "Queue", "Queue 4" at work, or in the warning colour with "!" how many need the person ("Queue 2 !"). */
@Composable
internal fun QueueChip(count: Int, needs: Boolean, onClick: () -> Unit) {
    val words = "Queue" + (if (count > 0) " $count" else "") + if (needs) " !" else ""
    val said = "Queue" + when { needs -> if (count == 1) ", 1 needs you" else ", $count need you"; count > 0 -> ", $count working or waiting"; else -> "" }
    Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClickLabel = "Open", onClick = onClick)
        .semantics(mergeDescendants = true) { contentDescription = said }, contentAlignment = Alignment.Center) {
        val ink = if (needs) T.warning else T.text2
        Box(Modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, if (needs) T.warning else T.outlineVariant, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
            Text(words, style = Type.body.copy(fontWeight = FontWeight.Medium, color = ink, fontFeatureSettings = "tnum"), maxLines = 1,
                modifier = Modifier.clearAndSetSemantics { })
        }
    }
}
