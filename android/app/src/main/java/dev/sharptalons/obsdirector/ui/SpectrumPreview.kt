package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.sharptalons.obsdirector.audio.ExampleSound
import dev.sharptalons.obsdirector.audio.SpectrumAnalyser
import dev.sharptalons.obsdirector.audio.SpectrumAverage
import dev.sharptalons.obsdirector.audio.SpectrumSpeed
import dev.sharptalons.obsdirector.core.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** What the Spectrum page's sliders stand at while they are being slid, before it is saved (null: as saved). */
internal object SpectrumLive {
    var average by mutableStateOf<Int?>(null)
    var speed by mutableStateOf<Int?>(null)
}

/** Runs the example sound through an analyser, a frame at a time, while the preview can be seen. */
internal class ExampleSpectrum(private val lifecycle: Lifecycle) {
    var seen by mutableStateOf(true)

    suspend fun run(analyser: SpectrumAnalyser, drawn: () -> Unit) {
        val sound = withContext(Dispatchers.Default) { ExampleSound() }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                if (!seen) { snapshotFlow { seen }.first { it }; analyser.rested() }
                val now = withFrameNanos { it }
                val s = Prefs.settings.value
                val speed = SpectrumSpeed.of(SpectrumLive.speed ?: s.spectrumSpeed)
                val average = SpectrumAverage.of(SpectrumLive.average ?: s.spectrumAverage)
                withContext(Dispatchers.Default) { analyser.made({ l, r -> sound.read(now, l, r) }, now, speed, average) }
                drawn()
            }
        }
    }
}

/** The Spectrum page's small live picture: the real analyser drawing a made-up sound, so both sliders are seen working. */
@Composable
internal fun SpectrumPreview() {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val example = remember(lifecycle) { ExampleSpectrum(lifecycle) }
    val shape = RoundedCornerShape(20.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 4.dp), contentAlignment = Alignment.Center) {
        // 16:9, and no taller than a short window has room for
        val width = minOf(maxWidth, 360.dp)
        Box(Modifier.size(width, width * 9f / 16f).clip(shape).background(SpectrumColours.ground).border(1.dp, SpectrumColours.edge, shape)
            .onGloballyPositioned { example.seen = it.boundsInWindow().height > 0f }) {
            SpectrumGraph(example = example)
            Text("Example", style = Type.small.copy(color = T.text2), modifier = Modifier.align(Alignment.TopStart).padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
}
