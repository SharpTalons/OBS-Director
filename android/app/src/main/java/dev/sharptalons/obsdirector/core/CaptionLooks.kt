package dev.sharptalons.obsdirector.core

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.pow

/** How a look shows the word being said: in another colour, in a box, alone, or each word as it comes. */
enum class SpokenWord { NONE, COLOUR, BOX, ALONE, BUILD }

/**
 * The ten looks captions can have, stored by [id]. [size] is the letters' height on a 1080 frame; [back] the band's colour
 * (null: none) with [seeThrough] its see-through share, 0..100; [outline]: the letters have an edge of [edge] round them.
 */
enum class CaptionLook(
    val id: String, val label: String, val size: Float, val text: Int, val back: Int?, val seeThrough: Int = 30, val spoken: Int = CaptionColours.YELLOW,
    val edge: Int? = null, val outline: Float = 0f, val shadow: Boolean = false, val word: SpokenWord = SpokenWord.COLOUR, val capitals: Boolean = false,
    val serif: Boolean = false, val left: Boolean = false,
) {
    CLASSIC("classic", "Classic", 64f, CaptionColours.WHITE, CaptionColours.BLACK),
    OUTLINE("outline", "Outline", 66f, CaptionColours.WHITE, null, edge = CaptionColours.BLACK, outline = 0.16f),
    BIG("bigbold", "Big bold", 104f, CaptionColours.WHITE, null, edge = CaptionColours.BLACK, outline = 0.22f, capitals = true),
    HIGHLIGHT("highlight", "Highlight", 64f, CaptionColours.WHITE, null, spoken = CaptionColours.BLUE, shadow = true, word = SpokenWord.BOX),
    YELLOW("yellow", "Yellow", 66f, CaptionColours.BRIGHT_YELLOW, null, shadow = true, word = SpokenWord.NONE),
    ONE_WORD("oneword", "One word", 150f, CaptionColours.WHITE, null, edge = CaptionColours.BLACK, outline = 0.18f, word = SpokenWord.ALONE),
    BUILD_UP("buildup", "Build up", 64f, CaptionColours.WHITE, CaptionColours.BLACK, word = SpokenWord.BUILD),
    LIGHT("lightband", "Light band", 64f, CaptionColours.INK, CaptionColours.NEAR_WHITE, seeThrough = 5, spoken = CaptionColours.BLUE),
    SIDE("sideline", "Side line", 60f, CaptionColours.WHITE, CaptionColours.NAVY, seeThrough = 20, edge = CaptionColours.YELLOW, left = true),
    ELEGANT("elegant", "Elegant", 66f, CaptionColours.WHITE, null, shadow = true, word = SpokenWord.NONE, serif = true);

    /** the "Light up each word" switch: not where a look has no lit word, or is nothing without it */
    val canLight: Boolean get() = word == SpokenWord.COLOUR

    companion object {
        /** An unknown name (a newer app's) is Classic. */
        fun of(id: String): CaptionLook = entries.firstOrNull { it.id == id } ?: CLASSIC
    }
}

/** Colours as 0xAARRGGBB, and which ones read against which. */
object CaptionColours {
    const val WHITE = 0xFFFFFFFF.toInt()
    const val BLACK = 0xFF000000.toInt()
    const val YELLOW = 0xFFFFD66B.toInt()
    const val BRIGHT_YELLOW = 0xFFFFDE4D.toInt()
    /** dark enough that white letters read best on it */
    const val BLUE = 0xFF1D66E0.toInt()
    const val CHURCH_BLUE = 0xFF004787.toInt()
    const val INK = 0xFF14161C.toInt()
    const val NEAR_WHITE = 0xFFF4F6FA.toInt()
    const val NAVY = 0xFF0B1024.toInt()

    /** the ready colours: those Words are drawn in and the plain ones */
    val READY = listOf(WHITE to "White", BLACK to "Black", YELLOW to "Yellow", BLUE to "Blue", CHURCH_BLUE to "Church blue",
        0xFF35C46A.toInt() to "Green", 0xFFE5484D.toInt() to "Red", 0xFF9B6BDF.toInt() to "Purple", 0xFFFF8A3D.toInt() to "Orange")

    private fun part(v: Int): Double { val c = (v and 255) / 255.0; return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4) }
    fun light(c: Int): Double = 0.2126 * part(c shr 16) + 0.7152 * part(c shr 8) + 0.0722 * part(c)
    /** 1 (the same) to 21 (black on white), as WCAG counts it */
    fun contrast(a: Int, b: Int): Double { val x = light(a); val y = light(b); return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05) }
    /** black or white, whichever reads better on [c] */
    fun on(c: Int): Int = if (contrast(c, BLACK) >= contrast(c, WHITE)) BLACK else WHITE

    /** hue 0..360 and lightness 0..1 at full strength, as the picker's two sliders give them */
    fun of(hue: Float, lightness: Float): Int {
        val l = lightness.coerceIn(0f, 1f)
        val chroma = 1f - abs(2 * l - 1)
        val h = ((hue % 360 + 360) % 360) / 60f
        val x = chroma * (1 - abs(h % 2 - 1))
        val (r, g, b) = when (h.toInt()) { 0 -> Triple(chroma, x, 0f); 1 -> Triple(x, chroma, 0f); 2 -> Triple(0f, chroma, x); 3 -> Triple(0f, x, chroma); 4 -> Triple(x, 0f, chroma); else -> Triple(chroma, 0f, x) }
        val m = l - chroma / 2
        fun byte(v: Float) = ((v + m) * 255).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (byte(r) shl 16) or (byte(g) shl 8) or byte(b)
    }

    /** the picker's two sliders for [c] */
    fun hueAndLight(c: Int): Pair<Float, Float> {
        val r = (c shr 16 and 255) / 255f; val g = (c shr 8 and 255) / 255f; val b = (c and 255) / 255f
        val max = maxOf(r, g, b); val min = minOf(r, g, b); val d = max - min
        val hue = if (d == 0f) 0f else 60 * when (max) { r -> ((g - b) / d + 6) % 6; g -> (b - r) / d + 2; else -> (r - g) / d + 4 }
        return hue to (max + min) / 2
    }

    fun hex(c: Int): String = "%06X".format(c and 0xFFFFFF)
    /** "#1a2B3c" or "1A2B3C"; null for anything else */
    fun fromHex(s: String): Int? = s.trim().removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16)?.let { it or BLACK }
}

/**
 * How a Clip Studio project shows its clip's captions. The words and their times come from the clip, never from here.
 * A colour that is null is the look's own, so choosing another look keeps only what the person changed.
 */
@Serializable
data class CaptionStyle(
    val on: Boolean = false,
    /** a [CaptionLook.id] */
    val look: String = "classic",
    /** the word being said is lit */
    val lit: Boolean = true,
    /** where its middle is, as shares of the frame; -1: the usual place */
    val x: Float = -1f,
    val y: Float = -1f,
    val scale: Float = 1f,
    val textColour: Int? = null,
    val backColour: Int? = null,
    val noBack: Boolean = false,
    /** how see-through the background is, 0..100 */
    val seeThrough: Int? = null,
    val spokenColour: Int? = null,
    val edgeColour: Int? = null,
) {
    val preset: CaptionLook get() = CaptionLook.of(look)
    val text: Int get() = textColour ?: preset.text
    /** the background's colour, not counting how see-through; null: none */
    val back: Int? get() = if (noBack) null else backColour ?: preset.back
    val clear: Int get() = (seeThrough ?: if (preset.back != null) preset.seeThrough else 30).coerceIn(0, 100)
    val spoken: Int get() = spokenColour ?: preset.spoken
    val edge: Int? get() = if (preset.edge == null) null else edgeColour ?: preset.edge

    /** whether the word being said looks different here, so its colour is of use */
    val showsSpoken: Boolean get() = preset.word == SpokenWord.BOX || preset.word == SpokenWord.COLOUR && lit

    /** the text can hardly be told from the background behind it */
    val hardToRead: Boolean get() = back?.let { clear < 80 && CaptionColours.contrast(text, it) < 3.0 } == true

    /** "Back to the look's own colours" */
    fun ownColours() = copy(textColour = null, backColour = null, noBack = false, seeThrough = null, spokenColour = null, edgeColour = null)

    val ownColoursOnly: Boolean get() = this == ownColours()
}
