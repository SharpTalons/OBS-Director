package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Replay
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Prefs

/**
 * The first-time guide (box 13): the first time the app is connected, three short steps, Connect, Listen and Clip, one at
 * a time in the sheet, each pointing out the real thing on Monitor by its name and a small drawing of it; then never again
 * (Settings can show them once more). Skip or ✕ closes it at any step.
 */
@Composable
fun GuideSheet(onDone: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val settings by Prefs.settings.collectAsState()
    val pc = Director.pc.collectAsState().value?.name ?: "the PC"
    val last = step == 2
    val (title, text) = when (step) {
        0 -> "You're connected" to "The app is linked to OBS Director on $pc. The top of Monitor says so. If it ever says it lost the connection, check the phone's Wi-Fi and that OBS is open there."
        1 -> "Listen to the mix" to "Switch on Listen on Monitor to hear what OBS records, through this phone or your earbuds, and see its level. The live mix is lowered while you play a clip."
        else -> "Clip the moments" to "Tap Start clip when something worth keeping begins and End when it's over. Missed the start? Clip that saves the last " +
            clipLength(settings.clipLastSec * 1000L) + ". Trim any clip later."
    }
    BoxSheet(title, "Step ${step + 1} of 3", onClose = onDone, closeName = "Close the guide",
        main = BoxKey(if (last) "Start" else "Next") { if (last) onDone() else step++ },
        // Back at the start, Skip at the end, in one row (first step: only Skip; last: only Back); with large text they may wrap
        foot = {
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                if (step > 0) BoxTextKey(BoxKey("Back") { step-- }, wide = false)
                else Spacer(Modifier.width(1.dp))
                if (!last) BoxTextKey(BoxKey("Skip", name = "Skip the guide") { onDone() }, wide = false)
            }
        }) {
        // where you are: a long dot for this step
        Row(Modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(3) { i -> Box(Modifier.height(8.dp).width(if (i == step) 22.dp else 8.dp).clip(RoundedCornerShape(4.dp)).background(if (i == step) T.primary else T.raised)) }
        }
        // the real thing, drawn small, with the name it has on Monitor
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(T.ground).padding(16.dp).semantics(mergeDescendants = true) {
            contentDescription = when (step) { 0 -> "Drawing of the top of Monitor: $pc, Connected"; 1 -> "Drawing of the Listen switch"; else -> "Drawing of the Start clip and Clip that keys" }
        }, contentAlignment = Alignment.Center) {
            when (step) {
                0 -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(T.raised), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(14.dp).clip(CircleShape).background(T.negative))
                    }
                    Column {
                        Text(pc, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
                        Text("Connected", style = Type.body.copy(color = Tints.ok.ink))
                    }
                }
                1 -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Outlined.Headphones, null, tint = T.text2)
                    Text("Listen", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
                    Box(Modifier.size(52.dp, 32.dp).clip(CircleShape).background(T.primary).padding(4.dp), contentAlignment = Alignment.CenterEnd) {
                        Box(Modifier.size(24.dp).clip(CircleShape).background(T.onPrimary))
                    }
                }
                else -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.weight(2f).heightIn(min = 52.dp).clip(RoundedCornerShape(16.dp)).background(T.primaryContainer).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                        Icon(Icons.Outlined.ContentCut, null, tint = T.onPrimaryContainer, modifier = Modifier.size(20.dp))
                        Text("Start clip", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.onPrimaryContainer))
                    }
                    Column(Modifier.weight(1.2f).heightIn(min = 52.dp).clip(RoundedCornerShape(16.dp)).background(T.secondaryContainer).padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Outlined.Replay, null, tint = T.onSecondaryContainer, modifier = Modifier.size(16.dp))
                            Text("Clip that", style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = T.onSecondaryContainer))
                        }
                        Text("last ${settings.clipLastSec} s", style = Type.small.copy(color = T.onSecondaryContainer))
                    }
                }
            }
        }
        Text(text, style = Type.bodyLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}
