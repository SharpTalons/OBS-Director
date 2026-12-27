package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.audio.Spectrum
import dev.sharptalons.obsdirector.audio.SpectrumAnalyser
import dev.sharptalons.obsdirector.audio.SpectrumSpeed
import dev.sharptalons.obsdirector.core.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** The lines of the frequency scale: 1, 2, 3 … 9 of each decade. The first of 100, 1k and 10k are a little stronger. */
private val GridHz: IntArray = buildList {
    var decade = 10
    while (decade <= 10_000) { for (i in 1..9) if (i * decade <= Spectrum.HIGH_HZ) add(i * decade); decade *= 10 }
}.toIntArray()

private val LabelHz = intArrayOf(20, 50, 100, 200, 500, 1_000, 2_000, 5_000, 10_000, 20_000)

/** The columns being drawn: the analysis works on one array while the other is on screen. */
private class Shown(n: Int) {
    var front = FloatArray(n) { Spectrum.FLOOR_DB }
    var back = FloatArray(n) { Spectrum.FLOOR_DB }
    fun swap() { val t = front; front = back; back = t }
}

/**
 * The live spectrum of the sound being heard, in the full player's 16:9 box: a frequency and a level scale with a
 * thin line over a soft fill, the levels' numbers in a strip of their own. It is analysed off the main thread, once a frame, only while this is on screen; paused or at the
 * end it falls to the floor and then nothing runs. Silence is an empty graph. [over] is laid on the box, and told how high the
 * frequencies' strip is, how wide the numbers' one, and how high the box.
 */
@Composable
internal fun SpectrumGraph(modifier: Modifier = Modifier, over: @Composable BoxScope.(foot: Dp, strip: Dp, height: Dp) -> Unit = { _, _, _ -> }) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        // ---- everything the drawing needs, made once for a size: nothing is made while it draws
        val measurer = rememberTextMeasurer()
        val style = Type.tiny.copy(fontWeight = FontWeight.Medium, color = Level.session.ink.copy(alpha = 0.78f))
        val hzText = remember(style, density) { LabelHz.map { measurer.measure(if (it >= 1000) "${it / 1000}k" else "$it", style, maxLines = 1) } }
        val dbText = remember(style, density) { List(LEVEL_STEPS + 1) { measurer.measure(if (it == 0) "0" else "${-10 * it}", style, maxLines = 1) } }
        val scale = remember(w, h, density, dbText) {
            SpectrumPlace(w.toFloat(), h.toFloat(), density.density, dbText.first().size.height.toFloat(), dbText.maxOf { it.size.width }.toFloat())
        }
        val hzStep = remember(scale, hzText) { scale.footStep(LabelHz, IntArray(hzText.size) { hzText[it].size.width }) }

        val columns = (scale.right / with(density) { 0.75.dp.toPx() }.coerceAtLeast(1f)).toInt().coerceIn(2, 1024)
        val shown = remember(columns) { Shown(columns) }
        val frame = remember { mutableIntStateOf(0) }
        LaunchedEffect(columns) {
            val analyser = SpectrumAnalyser(columns)
            while (isActive) {
                val now = withFrameNanos { it }
                val sounding = ClipPlayer.playback.value.sounding
                val speed = SpectrumSpeed.of(Prefs.settings.value.spectrumSpeed)
                val alive = withContext(Dispatchers.Default) {
                    analyser.step(ClipPlayer.heard, now, sounding, speed).also { analyser.levels.copyInto(shown.back) }
                }
                shown.swap()
                frame.intValue++
                if (!sounding && !alive) {
                    ClipPlayer.playback.first { it.sounding }
                    analyser.rested()
                }
            }
        }

        val line = remember { Path() }
        val fill = remember { Path() }
        val stroke = remember(density) { Stroke(with(density) { 1.25.dp.toPx() }, cap = StrokeCap.Round, join = StrokeJoin.Round) }
        val soft = remember(scale) { Brush.verticalGradient(listOf(T.primary.copy(alpha = 0.34f), T.primary.copy(alpha = 0.04f)), startY = scale.top, endY = scale.bottom) }

        Canvas(Modifier.fillMaxSize().testTag("spectrum").clearAndSetSemantics { contentDescription = "Live spectrum of the sound" }) {
            val hair = 1.dp.toPx().coerceAtLeast(1f)
            for (hz in GridHz) {
                val x = scale.x(hz.toDouble())
                val strong = hz == 100 || hz == 1_000 || hz == 10_000
                drawLine(if (strong) StrongLine else FaintLine, Offset(x, 0f), Offset(x, scale.bottom), hair)
            }
            for (i in 0..LEVEL_STEPS) {
                val y = scale.y(-10f * i)
                drawLine(FaintLine, Offset(0f, y), Offset(scale.right, y), hair)
            }

            frame.intValue // drawn again with each analysis
            curve(shown.front, scale, line, fill)
            // the graph ends where the numbers' strip starts
            clipRect(right = scale.right) {
                drawPath(fill, soft)
                drawPath(line, T.onPrimaryContainer, style = stroke)
            }

            val footY = size.height - scale.textH - 5.dp.toPx()
            for (i in LabelHz.indices step hzStep) {
                val t = hzText[i]
                drawText(t, topLeft = Offset(scale.footCentre(LabelHz[i], t.size.width) - t.size.width / 2f, footY))
            }
            for (i in 0..LEVEL_STEPS step scale.dbStep) {
                val t = dbText[i]
                drawText(t, topLeft = Offset(scale.numbersEnd - t.size.width, scale.y(-10f * i) - t.size.height / 2f))
            }
        }
        with(density) { over((h - scale.bottom).toDp(), (w - scale.right).toDp(), h.toDp()) }
    }
}

private val FaintLine = Color.White.copy(alpha = 0.07f)
private val StrongLine = Color.White.copy(alpha = 0.16f)

/**
 * The spectrum as a line and the fill under it, into [line] and [fill]: only where there is sound above the floor, and nothing
 * above half the sample rate.
 */
private fun curve(levels: FloatArray, scale: SpectrumPlace, line: Path, fill: Path) {
    line.rewind()
    fill.rewind()
    // a column stands at its middle
    val n = levels.size
    var open = false
    var lastX = 0f
    val width = scale.right
    for (i in 0 until n) {
        val v = levels[i]
        val x = width * (i + 0.5f) / n
        val sound = !v.isNaN() && v > Spectrum.FLOOR_DB
        if (sound) {
            val y = scale.y(minOf(v, 0f))
            if (!open) {
                val from = if (i == 0) x else width * (i - 0.5f) / n
                line.moveTo(from, if (i == 0) y else scale.bottom)
                fill.moveTo(from, scale.bottom)
                open = true
            }
            line.lineTo(x, y)
            fill.lineTo(x, y)
            lastX = x
        } else if (open) {
            if (!v.isNaN()) { line.lineTo(x, scale.bottom); lastX = x }
            fill.lineTo(lastX, scale.bottom)
            fill.close()
            open = false
        }
    }
    if (open) { fill.lineTo(lastX, scale.bottom); fill.close() }
}
