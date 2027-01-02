package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Prefs

/** Monitor while a PC this phone has been on isn't answering yet: no error, it is tried until it does or Cancel. */
@Composable
internal fun LookingForPc(onConnect: () -> Unit, onOpenRecording: (String) -> Unit) {
    val pc by Director.pc.collectAsState()
    val settings by Prefs.settings.collectAsState()
    val name = pc?.name ?: settings.lastPcName.ifBlank { "the PC" }
    Column(Modifier.fillMaxWidth().semantics { paneTitle = "Monitor, looking for the PC" }, horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.padding(top = 12.dp).size(150.dp).clip(CookieShape(10, 0.07f)).background(T.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.DesktopWindows, null, tint = T.onPrimaryContainer, modifier = Modifier.size(64.dp))
        }
        Text("Looking for $name", style = Type.display, textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite })
        Text("It connects by itself once the PC is on, with OBS or the OBS Director app open, on the same Wi-Fi.",
            style = Type.bodyLarge.copy(color = T.text2), textAlign = TextAlign.Center)
        CircularProgressIndicator(Modifier.padding(vertical = 8.dp).size(32.dp), color = T.primary, strokeWidth = 3.dp)
        TonalKey("Cancel", Modifier.fillMaxWidth().semantics { contentDescription = "Cancel looking for $name" }) { Director.disconnect() }
        TextKey("Choose another PC") { onConnect() }
        Text("Your recordings and clips are still here.", style = Type.body.copy(color = T.text2), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
        TextKey("Open Recordings") { onOpenRecording("") }
    }
}
