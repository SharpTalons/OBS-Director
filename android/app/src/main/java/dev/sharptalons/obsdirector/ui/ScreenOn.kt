package dev.sharptalons.obsdirector.ui

import android.view.View
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * The screen stays on while [on]: put wherever a video plays. An empty view of its own, so that two of them (or the rest of
 * the window) never switch each other off.
 */
@Composable
internal fun KeepScreenOn(on: Boolean) {
    AndroidView(factory = { View(it) }, modifier = Modifier.size(0.dp), update = { it.keepScreenOn = on })
}
