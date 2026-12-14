package dev.sharptalons.obsdirector.ui

import kotlin.math.pow
import kotlinx.coroutines.launch

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.R

/**
 * Design tokens, the same names as the design canvas (DESIGN.md). Dark only, by design: the app
 * is used in dark rooms. Text colours meet WCAG AA on [ground] and [surface].
 *
 * Since 0.16 the ground is true black, sections are divided by [rule] hairlines instead of sitting
 * in grey cards, and blue is the one accent: red is for recording, amber only for a real warning.
 */
object T {
    // the desk chat: this phone's bubbles in the accent's dark blue, everyone else's in grey
    val chatOut = Color(0xFF173A63)
    val chatOutMuted = Color(0xFFA9C6EA)
    val chatIn = Color(0xFF1C1C20)
    // the Adjust waveform and the dropped-frames chart
    val waveform = Color(0xFF55555C)
    val waveGap = Color(0x40D9A441)
    val waveSelection = Color(0x2944A282)
    val chartEmpty = Color(0xFF2A2A2E)
    val ground = Color(0xFF000000)
    val surface = Color(0xFF111113) // sheets and dialogs
    val surface2 = Color(0xFF18181B)
    val sunken = Color(0xFF0C0C0E)
    val raised = Color(0xFF222226) // the "control" fill: secondary buttons, tracks
    val border = Color(0xFF1F1F23)
    val rule = Color(0xFF1F1F23) // the hairline between sections
    val control = Color(0xFF333338) // strong lines, switch off
    val text = Color(0xFFFFFFFF)
    val text2 = Color(0xFFC9CBD0)
    val muted = Color(0xFFA6A8AE)
    /** Blue for text and outlines on dark (orange in the debug build, so it can't be mistaken for the real app). */
    val accent = Color(0xFF7FB0EC)
    /** Blue for filled buttons: white text on it is 5.8:1. */
    val blue = Color(0xFF2B66B0)
    val positive = Color(0xFF4CC38A)
    val negative = Color(0xFFFF5C76)
    val warning = Color(0xFFF2C46B)
    val idle = Color(0xFF333338)
    val onRec = Color(0xFF1A0B0E)
    /** Dark text on a green, amber or red badge. */
    val onBadge = Color(0xFF0B1A12)
    val video = Color(0xFF000000)
    val meter = Color(0xFFD8D8DC)
    val pillNegBg = Color(0xFF3A1B22)
    val pillWarnBg = Color(0xFF33291A)
    val pillOkBg = Color(0xFF183327)
    val pillOkInk = Color(0xFF6EDDA8)
    val pillNeutralBg = Color(0xFF222226)
    val pillNeutralInk = Color(0xFFC9CBD0)
    val clipGreen = Color(0xFF4CC38A)
}

/** A tinted tile or chip: a dark background and a light ink of one hue. Colour means category. */
data class Tint(val bg: Color, val ink: Color)

object Tints {
    val rec = Tint(Color(0xFF3A1B22), Color(0xFFFF8A9C))      // recording, clips, live
    val ok = Tint(Color(0xFF183327), Color(0xFF6EDDA8))       // good status, connection
    val blue = Tint(Color(0xFF172A40), Color(0xFF7FB0EC))     // play, info, bitrate
    val teal = Tint(Color(0xFF14303A), Color(0xFF5FD4E8))     // listening, adjust
    val amber = Tint(Color(0xFF33291A), Color(0xFFF2C46B))    // warnings, notes, controls
    val orange = Tint(Color(0xFF3A2614), Color(0xFFF7A35C))   // alerts
    val purple = Tint(Color(0xFF2A2340), Color(0xFFB9A2FF))   // disk, audio on the phone, share
    val neutral = Tint(Color(0xFF222226), Color(0xFFFFFFFF))
}

/** OBS's own meter colours: green to -20 dB, yellow to -9 dB, red above; dim when unlit. */
object MeterColors {
    val green = Color(0xFF4CFF4C)
    val yellow = Color(0xFFFFFF4C)
    val red = Color(0xFFFF4C4C)
    val greenOff = Color(0xFF1F4A1F)
    val yellowOff = Color(0xFF4A4A1F)
    val redOff = Color(0xFF4A1F1F)
}

/** Stage mode: dim, low-glare colours on black. */
object Stage {
    val ground = Color(0xFF000000)
    val text = Color(0xFFD4D5D8)
    val time = Color(0xFFE2E3E6)
    val muted = Color(0xFF9A9CA2)
    val hint = Color(0xFF8E9096)
    val rec = Color(0xFFB23A4D)
    val clip = Color(0xFF5A1E28)
    /** The idle Clip button's outline: dim, but plain to see in a dark room. */
    val clipLine = Color(0xFFA33A4D)
    val clipInk = Color(0xFFF0C9CF)
    val clipLabel = Color(0xFFE3B5BD)
    val surface = Color(0xFF0D0D0D)
    // the meter: still dim for a dark room, but bright enough to read at a glance
    val track = Color(0xFF1C1C1C)
    val green = Color(0xFF3E9E4C)
    /** Exit stage mode: a dim blue pill, easy to find in the dark and nothing like the red Clip button */
    val exit = Color(0xFF172A40)
    val exitInk = Color(0xFF8DBBF0)
    val yellow = Color(0xFFB0AD3A)
    val red = Color(0xFFB03A4A)
}

/** Roboto throughout (Apache 2.0, bundled so every phone shows the same type). */
val Sans = FontFamily(
    Font(R.font.roboto_regular, FontWeight.Normal),
    Font(R.font.roboto_medium, FontWeight.Medium),
    Font(R.font.roboto_medium, FontWeight.SemiBold),
    Font(R.font.roboto_bold, FontWeight.Bold),
)

/** Timecodes and figures: Roboto too, with fixed-width digits so numbers don't jitter. */
val Mono = Sans
private const val TABULAR = "tnum"

object Type {
    val title = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, color = T.text)
    val finding = TextStyle(fontFamily = Sans, fontSize = 14.sp, lineHeight = 20.sp, color = T.text)
    val cardTitle = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = T.text)
    val body = TextStyle(fontFamily = Sans, fontSize = 14.sp, lineHeight = 20.sp, color = T.text)
    val small = TextStyle(fontFamily = Sans, fontSize = 12.sp, lineHeight = 17.sp, color = T.muted)
    val label = TextStyle(fontFamily = Sans, fontSize = 12.sp, color = T.muted)
    val timecode = TextStyle(fontFamily = Mono, fontFeatureSettings = TABULAR, fontWeight = FontWeight.Medium, fontSize = 34.sp, letterSpacing = (-0.5).sp, color = T.text)
    val figure = TextStyle(fontFamily = Mono, fontFeatureSettings = TABULAR, fontSize = 16.sp, color = T.text)
    val mono = TextStyle(fontFamily = Mono, fontFeatureSettings = TABULAR, fontSize = 14.sp, color = T.text)
}

@Composable
fun DirectorTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = T.text,
            onPrimary = Color.Black,
            secondary = T.blue,
            background = T.ground,
            surface = T.surface,
            onSurface = T.text,
            onBackground = T.text,
            error = T.negative,
            outline = T.control,
        ),
    ) {
        // every tappable thing (buttons, tiles, rows, switches, tabs) sounds and ticks on release
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.foundation.LocalIndication provides FeedbackIndication,
            content = content,
        )
    }
}

/**
 * Touch feedback, part of the design system next to the colours and type: what a tap sounds
 * like and how the phone vibrates. Volume and strength come from Settings; these are the fixed
 * parts. Documented in docs/DESIGN.md.
 */
object FeedbackTokens {
    /** The tap: one clean tap from the supplied recording (the one at 0.60 s), cut to 60 ms with a
     *  15 ms fade, then compressed and brought up to −0.5 dBFS peak (−13 dBFS average) so it is
     *  full and clear. res/raw/touch_tap.wav, and src/web/tap.wav for the browser. */
    const val TAP_SOUND = "touch_tap"
    /** Touch sound levels in Settings, on a loudness scale: 25, 50, 75 and 100% play at these dB. */
    val TAP_LEVEL_DB = floatArrayOf(-12f, -6f, -3f, 0f)
    /** The gain for a Touch sound setting, 0 = off. */
    fun tapGain(percent: Int): Float = when {
        percent <= 0 -> 0f
        else -> 10f.pow(TAP_LEVEL_DB[((percent + 12) / 25 - 1).coerceIn(0, 3)] / 20f)
    }
    /** Taps can overlap when tapping fast. */
    const val TAP_STREAMS = 3
    /** Default touch sound volume, percent (0 = off). */
    const val TAP_DEFAULT_VOLUME = 50

    /** The tap's vibration for light, medium and strong: how long (ms) and how strong (1..255). */
    val TAP_MS = longArrayOf(18, 28, 40)
    val TAP_AMPLITUDE = intArrayOf(140, 210, 255)
    /** Strength of the longer buzzes (amplitude 1..255) for light, medium and strong. */
    val BUZZ_AMPLITUDE = intArrayOf(140, 210, 255)
    /** Buzz length for light, medium and strong (and the only lever on phones that can't vary strength). */
    val BUZZ_LENGTH_SCALE = floatArrayOf(0.8f, 1.2f, 1.6f)

    // Vibration patterns: off/on pairs in ms, starting with a pause.
    /** A clip starts: one short tap. */
    val CLIP_START = longArrayOf(0, 30)
    /** A clip is saved: two short taps. */
    val CLIP_SAVED = longArrayOf(0, 30, 70, 30)
    /** A message in the desk chat. */
    val MESSAGE = longArrayOf(0, 60, 80, 60)
    /** An alert. */
    val ALERT = longArrayOf(0, 300, 120, 300)
    /** A severe alert (recording stopped, disk nearly full). */
    val ALERT_SEVERE = longArrayOf(0, 400, 150, 400, 150, 400)
    /** The connection to the PC dropped. */
    val LINK_LOST = longArrayOf(0, 300, 120, 300)
    /** Preview when the strength is changed in Settings. */
    val PREVIEW = longArrayOf(0, 60, 90, 60)
}

/** The app's tap: Material's ripple, plus the touch sound and vibration tick when a press lands. */
object FeedbackIndication : androidx.compose.foundation.IndicationNodeFactory {
    override fun create(interactionSource: androidx.compose.foundation.interaction.InteractionSource): androidx.compose.ui.node.DelegatableNode =
        FeedbackNode(interactionSource, androidx.compose.material3.ripple().create(interactionSource))
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 7
}

private class FeedbackNode(
    private val source: androidx.compose.foundation.interaction.InteractionSource,
    ripple: androidx.compose.ui.node.DelegatableNode,
) : androidx.compose.ui.node.DelegatingNode() {
    init { delegate(ripple) }
    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { if (it is androidx.compose.foundation.interaction.PressInteraction.Release) dev.sharptalons.obsdirector.core.Feedback.tap() }
        }
    }
}
