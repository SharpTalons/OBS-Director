package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.core.Feedback
import kotlin.math.roundToInt

/**
 * A setting that is an amount on a scale: its name, the chosen one in words at the right, a stepped slider under them and,
 * where they help, words at its two ends. A drag sideways moves it (an up-and-down one scrolls the page), the arrow keys
 * too. [onStep] hears every step as it is reached; [onPick] only the one let go of, and only if the person moved it, so a
 * [stored] value between two steps stays as it is until then.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AmountSlider(
    name: AnnotatedString,
    steps: Int,
    stored: Int,
    words: (Int) -> String,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    sub: String? = null,
    ends: Pair<String, String>? = null,
    said: (Int) -> String = { spoken(words(it)) },
    onStep: (Int) -> Unit = { Feedback.mark() },
    below: @Composable (Int) -> Unit = {},
) {
    var at by remember(stored) { mutableIntStateOf(stored) }
    var moved by remember(stored) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(name, style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), modifier = Modifier.padding(end = 12.dp))
            // (the slider says it)
            Text(words(at), style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = T.primary), modifier = Modifier.clearAndSetSemantics { })
        }
        if (sub != null) Text(sub, style = Type.support.copy(color = T.text2), modifier = Modifier.padding(bottom = 6.dp))
        // (the state form of the slider is the one that takes a handle of our size)
        val state = remember(stored, steps) { SliderState(stored.toFloat(), steps - 2, trackRange = 0f..(steps - 1).toFloat()) }
        val touch = remember { MutableInteractionSource() }
        val colours = SliderDefaults.colors(thumbColor = T.primary, activeTrackColor = T.primary, inactiveTrackColor = T.raised,
            activeTickColor = T.onPrimary, inactiveTickColor = T.text2)
        Slider(
            state = state,
            onValueChange = { v ->
                state.value = v
                val i = v.roundToInt().coerceIn(0, steps - 1)
                if (i != at) { at = i; moved = true; onStep(i) }
            },
            onValueChangeFinished = { if (moved) { moved = false; onPick(at) } },
            colors = colours,
            interactionSource = touch,
            // the handle gives the slider its height: a full 48 to touch
            thumb = { SliderDefaults.Thumb(touch, colors = colours, thumbSize = DpSize(4.dp, 48.dp)) },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = name.text; stateDescription = said(at) },
        )
        if (ends != null) Row(Modifier.fillMaxWidth().clearAndSetSemantics { }, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(ends.first, style = Type.support.copy(color = T.text2))
            Text(ends.second, style = Type.support.copy(color = T.text2))
        }
        below(at)
    }
}
