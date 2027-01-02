package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoDelete
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * The lines of a session card about its sound: silence let go at its ends, time the phone was away, and the card of a live
 * session that has nothing in it yet.
 */

/** "3 h of silence removed, 173 MB saved"; null under a minute. */
internal fun silenceWords(cutMs: Long, bytes: Long): String? {
    val min = (cutMs + 30_000) / 60_000
    if (cutMs < 60_000) return null
    val time = listOfNotNull("${min / 60} h".takeIf { min >= 60 }, "${min % 60} min".takeIf { min % 60 > 0 }).joinToString(" ")
    val mb = (bytes + 500_000) / 1_000_000
    return "$time of silence removed, " + (if (mb < 1) "under 1 MB" else "$mb MB") + " saved"
}

/** "You were away 10:20 – 10:34". */
internal fun awayWords(fromAt: Long, toAt: Long): String {
    val hm = SimpleDateFormat("HH:mm", Locale.getDefault())
    return "You were away ${hm.format(Date(fromAt))} – ${hm.format(Date(toAt))}"
}

@Composable
internal fun SilenceLine(words: String) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp).semantics(mergeDescendants = true) { },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.ContentCut, null, tint = T.text2, modifier = Modifier.size(18.dp))
        Text(words, style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"), modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun AwayLine(words: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp).semantics(mergeDescendants = true) { },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.WifiOff, null, tint = T.text2, modifier = Modifier.size(18.dp))
        Text(words, style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"))
        // a line to the card's edge, where there is room for one
        Box(Modifier.weight(1f).height(1.dp).background(T.border))
    }
}

/** A live session with no sound, no clip and no recording: its ring is dashed, as it goes by itself if it stays so. */
@Composable
internal fun EmptyLiveCard(at: Long, lengthMs: Long) {
    val dash = T.outline
    Column(Modifier.fillMaxWidth().drawBehind {
        val w = 2.dp.toPx()
        drawRoundRect(dash, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(28.dp.toPx()),
            style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))))
    }.padding(horizontal = 18.dp, vertical = 16.dp).semantics(mergeDescendants = true) { }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.widthIn(min = 56.dp).heightIn(min = 36.dp).clip(RoundedCornerShape(14.dp)).background(T.surfaceHighest).padding(horizontal = 9.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center) {
                Text(remember(at) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(at)) },
                    style = Type.bodyLarge.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false)
            }
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                Text("Listening now · " + clipLength(lengthMs), style = Type.bodyLarge.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"))
                Text("No sound yet, no clips", style = Type.body.copy(color = T.text2))
            }
            Icon(Icons.AutoMirrored.Outlined.VolumeOff, null, tint = T.text2, modifier = Modifier.size(24.dp))
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(2.dp).background(T.outlineVariant).clearAndSetSemantics { })
        Text("If it stays empty, it is removed by itself when it ends.", style = Type.body.copy(color = T.text2))
    }
}

/** The message when such a session has gone, with its picture. */
@Composable
internal fun EmptyRemovedWords(words: String) {
    Row(Modifier.semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(Icons.Outlined.AutoDelete, null, modifier = Modifier.size(24.dp))
        Column {
            Text(words.substringBefore('\n'), style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.inverseOnSurface))
            Text(words.substringAfter('\n'), style = Type.body.copy(color = T.inverseOnSurface))
        }
    }
}
