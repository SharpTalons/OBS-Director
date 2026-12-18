package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Prefs

/**
 * The first time the app is connected: three short steps, Connect, Listen and Clip, one at a
 * time, then never again (Settings can show them once more). Skip closes it at any step.
 */
@Composable
fun Walkthrough(onDone: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val settings by Prefs.settings.collectAsState()
    val pc = Director.pc.collectAsState().value?.name ?: "the PC"
    val steps = listOf(
        Triple(Icons.Outlined.Computer, "You're connected", "The app is linked to OBS Director on $pc. If it ever says it lost the connection, check the phone's Wi-Fi and that OBS is open there."),
        Triple(Icons.Outlined.Headphones, "Listen to the mix", "Switch on Listen to hear what OBS records, through this phone or your earbuds, and see its level. The live mix is lowered while you play a clip."),
        Triple(Icons.Outlined.ContentCut, "Clip the moments", "Tap Start clip when something worth keeping begins and End when it's over. Missed the start? Clip that saves the last " +
            clipLength(settings.clipLastSec * 1000L) + ". Trim any clip later."),
    )
    val (icon, title, text) = steps[step]
    val last = step == steps.lastIndex
    Dialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(24.dp).widthIn(max = 440.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(T.surfaceHigh).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // where you are: a long dot for this step
            Row(Modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                steps.indices.forEach { i ->
                    Box(Modifier.height(8.dp).width(if (i == step) 22.dp else 8.dp).clip(RoundedCornerShape(4.dp)).background(if (i == step) T.primary else T.raised))
                }
            }
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(T.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = T.onPrimaryContainer, modifier = Modifier.size(28.dp))
            }
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = Type.lead.copy(color = T.text), modifier = Modifier.semantics { heading() })
                Text(text, style = Type.bodyLarge.copy(color = T.text))
                Text("Step ${step + 1} of ${steps.size}", style = Type.meta.copy(color = T.text2))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!last) TextAction("Skip", T.accent, onDone)
                Spacer(Modifier.weight(1f))
                if (step > 0) TextAction("Back", T.accent) { step-- }
                Text(if (last) "Start" else "Next", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.onPrimary),
                    modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(T.primary)
                        .clickable(role = Role.Button) { if (last) onDone() else step++ }.padding(horizontal = 24.dp).wrapContentHeight())
            }
        }
    }
}

@Composable
private fun TextAction(label: String, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Text(label, style = Type.body.copy(fontWeight = FontWeight.Medium, color = color),
        modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp).wrapContentHeight())
}
