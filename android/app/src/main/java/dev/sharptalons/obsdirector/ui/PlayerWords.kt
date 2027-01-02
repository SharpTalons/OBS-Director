package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.CaptionEdits
import dev.sharptalons.obsdirector.core.CaptionLine
import dev.sharptalons.obsdirector.core.CaptionStore
import dev.sharptalons.obsdirector.core.CaptionVideo
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.playing

/*
 * The clip's captions in the players (CC): on the picture over a video, word by word under the spectrum. A tap on the words
 * opens the captions page at that line.
 */

/** The captions of [c] as it is cut now, in its playing time; empty when it has none. */
@Composable
internal fun rememberLines(c: Clip?): List<CaptionLine> {
    val all by CaptionStore.all.collectAsState()
    val captions = c?.let { all[it.id] }
    return remember(captions, c) { if (c == null) emptyList() else captions?.playing(c).orEmpty() }
}

/** The line said at [t] of [lines], else the last one said (it stays up through a pause); -1 before the first. */
internal fun lineSaid(lines: List<CaptionLine>, t: Long): Int {
    val i = CaptionEdits.lineAt(lines, t)
    return if (i >= 0) i else lines.indexOfLast { it.toMs <= t }
}

/** The CC key: the words on or off, kept as a setting. */
@Composable
internal fun CcKey(on: Boolean, modifier: Modifier = Modifier, overPicture: Boolean = false, onChange: (Boolean) -> Unit) {
    Box(modifier.size(48.dp).clip(CircleShape).background(if (on) T.primary else if (overPicture) T.overPicture else T.raised)
        .toggleable(on, role = Role.Switch, onValueChange = onChange).semantics { contentDescription = "Captions" }, contentAlignment = Alignment.Center) {
        Text("CC", style = Type.body.copy(fontWeight = FontWeight.Bold, color = if (on) T.onPrimary else if (overPicture) Color.White else T.text))
    }
}

/** [line] on the picture, in a dark box; nothing between lines. */
@Composable
internal fun WordsOnPicture(lines: List<CaptionLine>, t: Long, modifier: Modifier = Modifier, onLine: (CaptionLine) -> Unit) {
    val line = lines.getOrNull(CaptionEdits.lineAt(lines, t)) ?: return
    Box(modifier.padding(horizontal = 16.dp).heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "Correct these words") { onLine(line) },
        contentAlignment = Alignment.Center) {
        Text(line.text, style = Type.bodyLarge.copy(color = Color.White, fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center, maxLines = 3,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.72f)).padding(horizontal = 12.dp, vertical = 5.dp))
    }
}

/** Under the spectrum: the line before, quiet, and the line being said, lit word by word. */
@Composable
internal fun WordsUnder(lines: List<CaptionLine>, t: Long, modifier: Modifier = Modifier, onLine: (CaptionLine) -> Unit) {
    val i = lineSaid(lines, t)
    val line = lines.getOrNull(i.coerceAtLeast(0)) ?: return
    val lit = if (i < 0) -1 else CaptionVideo.litWord(line, t)
    val said = buildAnnotatedString {
        line.words.forEachIndexed { n, w ->
            if (n > 0) append(" ")
            withStyle(SpanStyle(color = if (n == lit) T.primary else if (n < lit) T.text else T.text2)) { append(w.text) }
        }
    }
    Column(modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Correct these words") { onLine(line) }.padding(horizontal = 20.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (i > 0 && !bigText()) Text(lines[i - 1].text, style = Type.body.copy(color = T.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(said, style = Type.bodyLarge.copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
