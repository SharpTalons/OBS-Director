package dev.sharptalons.obsdirector.ui

import kotlin.math.pow
import kotlinx.coroutines.launch

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.R

/**
 * Design tokens, the same names as the design canvas (DESIGN.md), now in Material You: Material 3's
 * dark scheme built from the app's seed blue. Dark only, by design: the app is used in dark rooms.
 * Text colours meet WCAG AA on [ground] and [surface].
 */
object T {
    // Material 3 roles, from the seed blue (dark scheme)
    val primary = Color(0xFFA6C8FF)
    val onPrimary = Color(0xFF00315F)
    val primaryContainer = Color(0xFF004787)
    val onPrimaryContainer = Color(0xFFD5E3FF)
    val secondaryContainer = Color(0xFF3C4758)
    val onSecondaryContainer = Color(0xFFD8E3F8)
    val secondary = Color(0xFFBCC7DC)
    val tertiary = Color(0xFFDBBCE1)
    val tertiaryContainer = Color(0xFF573E5F)
    val onTertiaryContainer = Color(0xFFF8D8FE)
    val errorContainer = Color(0xFF93000A)
    val onErrorContainer = Color(0xFFFFDAD6)
    val outline = Color(0xFF8E9099)
    val outlineVariant = Color(0xFF44474E)
    /** surfaceContainerHigh and surfaceContainerHighest */
    val surfaceHigh = Color(0xFF282A2F)
    val surfaceHighest = Color(0xFF33353A)

    // the desk chat: this phone's bubbles in the primary container, everyone else's in a raised grey
    val chatOut = primaryContainer
    val chatOutMuted = Color(0xFFB4CBEE)
    val chatIn = surfaceHigh
    // a message's ticks: on its way or delivered, and seen
    val tickSent = Color(0xFF98A0AA)
    val tickSeen = Color(0xFF3FD8FF)
    // over pictures and video: what a key or a label on them sits on, so it reads on any picture
    val overPicture = Color(0x99000000)
    val playOverPicture = Color(0xB30A0C10)
    val lengthOverPicture = Color(0xB3000000)
    val videoVeil = Color(0x66000000)       // the full screen player, behind its controls
    val scrim = Color(0x99000000)           // behind a sheet
    // drawings that stand for a picture: a video's still, the speaker in it
    val stillTop = Color(0xFF55627C)
    val stillBottom = Color(0xFF1C2433)
    val stillSpeaker = Color(0xFF2A3242)
    /** the chosen option card, a faint blue */
    val chosenCard = Color(0x14A6C8FF)
    /** the lit stretches of a session's sound */
    val litStretch = Color(0x2E8AB4F8)
    /** behind the scissors of a part to be removed */
    val cutIcon = Color(0xFF3B1E1E)
    /** the heading of an amber note */
    val amberTitle = Color(0xFFFFD98F)

    // the Adjust waveform and the dropped-frames chart
    val waveform = Color(0xFF5C5F66)
    val waveGap = Color(0x40D9A441)
    val waveSelection = Color(0x24A6C8FF)
    val chartEmpty = Color(0xFF2A3340)
    val ground = Color(0xFF111318)          // surface
    val surface = Color(0xFF1D2024)         // surfaceContainer: cards
    val surface2 = Color(0xFF282A2F)        // surfaceContainerHigh
    /** the clip page's floating bar of actions */
    val actionBar = Color(0xFF24405F)
    val sunken = Color(0xFF191C20)          // surfaceContainerLow
    val raised = Color(0xFF33353A)          // surfaceContainerHighest: the "control" fill, tracks
    val border = Color(0xFF2B2E33)
    val rule = outlineVariant
    val control = Color(0xFF44474E)         // strong lines, switch off
    val text = Color(0xFFE2E2E9)            // onSurface
    val text2 = Color(0xFFC4C6D0)           // onSurfaceVariant
    val muted = Color(0xFFA3A5AE)
    /** Material's inverse roles, for the snackbar and the Undo bar: a light bar on the dark screen. */
    val inverseSurface = Color(0xFFE2E2E9)
    val inverseOnSurface = Color(0xFF2E3036)
    val inversePrimary = Color(0xFF2E5E9E)
    /** Blue for text, icons and outlines on dark: Material's primary. */
    val accent = primary
    /** The filled blue (buttons, the send button, a switch that's on), with [onBlue] on it. */
    val blue = primary
    val onBlue = onPrimary
    val positive = Color(0xFF6DD69C)
    val negative = Color(0xFFFFB4AB)        // error
    val warning = Color(0xFFF2C46B)
    val idle = Color(0xFF44474E)
    val onRec = Color(0xFF690005)           // onError
    /** Dark text on a green, amber or red badge. */
    val onBadge = Color(0xFF0B1A12)
    val video = Color(0xFF0B0B0D)
    val meter = Color(0xFFD8D8DC)
    val pillNegBg = Color(0xFF4A1A1C)
    val pillWarnBg = Color(0xFF3A2F17)
    val pillOkBg = Color(0xFF173628)
    val pillOkInk = Color(0xFF8FE3B4)
    val pillNeutralBg = secondaryContainer
    val pillNeutralInk = onSecondaryContainer
    val clipGreen = Color(0xFF6DD69C)
}

/** A tinted tile or chip: a dark background and a light ink of one hue. Colour means category. */
data class Tint(val bg: Color, val ink: Color)

object Tints {
    val rec = Tint(Color(0xFF4A1A1C), Color(0xFFFFB4AB))      // recording, clips, live
    val ok = Tint(Color(0xFF173628), Color(0xFF8FE3B4))       // good status, connection
    val blue = Tint(Color(0xFF004787), Color(0xFFD5E3FF))     // play, info, bitrate (primary container)
    val teal = Tint(Color(0xFF13363F), Color(0xFF9DD9EA))     // listening, adjust
    val amber = Tint(Color(0xFF3A2F17), Color(0xFFF2C46B))    // warnings, notes, controls
    val orange = Tint(Color(0xFF412A16), Color(0xFFFFB77C))   // alerts
    val purple = Tint(Color(0xFF573E5F), Color(0xFFF8D8FE))   // disk, audio on the phone, share (tertiary container)
    val neutral = Tint(Color(0xFF3C4758), Color(0xFFD8E3F8))  // secondary container
}

/**
 * The day a Recordings card is on, as a colour: a [container] tone (the date tile; softly, an open session's header) with its
 * [ink], and a [bright] tone with [onBright] (today's tile, the rail down an open card, the clip numbers). Calm hues so
 * services can be told apart while scrolling, and no date box by another of its colour; never green, amber or red, which stay for states. The day is always in words too.
 */
internal data class DayTone(val container: Color, val ink: Color, val bright: Color, val onBright: Color) {
    /** an open session's header: the container tone, softly, over the card's surface */
    val header: Color get() = container.copy(alpha = 0.14f)
    /** a session's time pill: the container tone */
    val pill: Color get() = container
    /** a date's box: the container tone, softly, over the page ground */
    val box: Color get() = container.copy(alpha = 0.22f).compositeOver(T.ground)
}

internal object DayTones {
    val sunday = DayTone(Color(0xFF3F75C0), Color.White, T.primary, T.onPrimary)                        // the app's own blue
    val saturday = DayTone(Color(0xFF327E90), Color.White, Color(0xFF7FD6E8), Color(0xFF00363F))         // teal
    val weekday = DayTone(Color(0xFF7C66BF), Color.White, Color(0xFFCDB8FF), Color(0xFF2A1860))          // violet
    val other = DayTone(Color(0xFFAD5A8A), Color.White, Color(0xFFFFB0D2), Color(0xFF4A0E30))             // rose, for a neighbour's sake
    fun of(hue: DayHue) = when (hue) { DayHue.SUNDAY -> sunday; DayHue.SATURDAY -> saturday; DayHue.WEEKDAY -> weekday; DayHue.OTHER -> other }
}

/** OBS's own meter colours: green to -20 dB, yellow to -9 dB, red above; dim when unlit. */
/** One colour per level, the same everywhere: a session is blue, a clip lavender, a video teal, words peach. */
object Level {
    val session = Tint(Color(0xFF00315F), Color(0xFFA6C8FF))
    val clip = Tint(Color(0xFF4F378B), Color(0xFFEADDFF))
    val clipSoft = Tint(Color(0xFF2E2546), Color(0xFFD0BCFF))
    val video = Tint(Color(0xFF00504A), Color(0xFF9CF2E8))
    val videoLine = Color(0xFF7FDCD0)
    val words = Tint(Color(0xFF6D3A14), Color(0xFFFFDBC8))
    val wordsLine = Color(0xFFFFB68A)
}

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
    val clip = Color(0xFF163A63)
    val clipInk = Color(0xFFD5E3FF)
    val clipLabel = Color(0xFFB4CBEE)
    val surface = Color(0xFF0D0D0D)
    val track = Color(0xFF141414)
    val green = Color(0xFF2E7D3A)
    /** Exit stage mode: a dim blue pill, easy to find in the dark and apart from the brighter Clip button */
    val exit = Color(0xFF172A40)
    val exitInk = Color(0xFF8DBBF0)
    val yellow = Color(0xFF8C8A2E)
    val red = Color(0xFF8C2E3A)
}

/** Roboto Flex throughout, Material You's typeface (SIL OFL 1.1, bundled so every phone shows the same type). */
val Sans = FontFamily(
    Font(R.font.roboto_flex_regular, FontWeight.Normal),
    Font(R.font.roboto_flex_medium, FontWeight.Medium),
    Font(R.font.roboto_flex_semibold, FontWeight.SemiBold),
    Font(R.font.roboto_flex_bold, FontWeight.Bold),
)

/** Timecodes and figures: Roboto Flex too, with fixed-width digits so numbers don't jitter. */
val Mono = Sans
private const val TABULAR = "tnum"

/** [sp] as text, never drawn under 10 sp at the usual size ([TextSize.atLeast]). */
fun atLeast(sp: Float): androidx.compose.ui.unit.TextUnit = dev.sharptalons.obsdirector.core.TextSize.atLeast(sp).sp

object Type {
    val title = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, color = T.text)
    /** Material's large screen title ("Monitor", "Settings"), under the top bar. */
    val display = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Normal, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.2).sp, color = T.text)
    val finding = TextStyle(fontFamily = Sans, fontSize = 14.sp, lineHeight = 20.sp, color = T.text)
    val cardTitle = TextStyle(fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = T.text)
    val body = TextStyle(fontFamily = Sans, fontSize = 14.sp, lineHeight = 20.sp, color = T.text)
    val small get() = TextStyle(fontFamily = Sans, fontSize = atLeast(12f), lineHeight = 17.sp, color = T.muted)
    val label get() = TextStyle(fontFamily = Sans, fontSize = atLeast(12f), color = T.muted)
    val timecode = TextStyle(fontFamily = Mono, fontFeatureSettings = TABULAR, fontWeight = FontWeight.Medium, fontSize = 34.sp, letterSpacing = (-0.5).sp, color = T.text)
    val figure = TextStyle(fontFamily = Mono, fontFeatureSettings = TABULAR, fontSize = 16.sp, color = T.text)
    val mono = TextStyle(fontFamily = Mono, fontFeatureSettings = TABULAR, fontSize = 14.sp, color = T.text)

    // The sizes the screens kept setting by hand, named once here (same size and line height as before).
    /** a row's main line, 15 sp */
    val row = body.copy(fontSize = 15.sp)
    /** a list item's main text or a card's heading, 16 sp */
    val bodyLarge = body.copy(fontSize = 16.sp)
    /** a section's lead line, 18 sp */
    val lead = body.copy(fontSize = 18.sp)
    /** supporting text set a size up, 14 sp */
    val support get() = small.copy(fontSize = 14.sp)
    /** a row's second line, 13 sp */
    val meta get() = small.copy(fontSize = atLeast(13f))
    /** the smallest print: scale marks and counts, 11 sp */
    val tiny get() = small.copy(fontSize = atLeast(11f))
    /** figures in a row's second line, 13 sp */
    val monoSmall = mono.copy(fontSize = 13.sp)
}

@Composable
fun DirectorTheme(content: @Composable () -> Unit) {
    // Material's own small print (badges, among others) keeps to the smallest size too
    val type = androidx.compose.material3.Typography().run {
        copy(labelSmall = labelSmall.copy(fontSize = atLeast(11f)), labelMedium = labelMedium.copy(fontSize = atLeast(12f)), bodySmall = bodySmall.copy(fontSize = atLeast(12f)))
    }
    MaterialTheme(
        typography = type,
        colorScheme = darkColorScheme(
            primary = T.primary,
            onPrimary = T.onPrimary,
            primaryContainer = T.primaryContainer,
            onPrimaryContainer = T.onPrimaryContainer,
            secondary = T.secondary,
            secondaryContainer = T.secondaryContainer,
            onSecondaryContainer = T.onSecondaryContainer,
            tertiary = T.tertiary,
            tertiaryContainer = T.tertiaryContainer,
            onTertiaryContainer = T.onTertiaryContainer,
            background = T.ground,
            surface = T.ground,
            surfaceContainerLowest = Color(0xFF0C0E13),
            surfaceContainerLow = T.sunken,
            surfaceContainer = T.surface,
            surfaceContainerHigh = T.surfaceHigh,
            surfaceContainerHighest = T.surfaceHighest,
            onSurface = T.text,
            onSurfaceVariant = T.text2,
            onBackground = T.text,
            error = T.negative,
            errorContainer = T.errorContainer,
            onErrorContainer = T.onErrorContainer,
            outline = T.outline,
            outlineVariant = T.outlineVariant,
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
    /** Touch sound levels in Settings, on a loudness scale: 25, 50, 75 and 100% play at these dB, the steps between in line. */
    val TAP_LEVEL_DB = floatArrayOf(-12f, -6f, -3f, 0f)
    /** The gain for a Touch sound setting, 0 = off. */
    fun tapGain(percent: Int): Float = when {
        percent <= 0 -> 0f
        else -> {
            val at = minOf(percent, 100) / 25f - 1
            val i = at.toInt().coerceIn(0, TAP_LEVEL_DB.size - 2)
            10f.pow((TAP_LEVEL_DB[i] + (TAP_LEVEL_DB[i + 1] - TAP_LEVEL_DB[i]) * (at - i)) / 20f)
        }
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
