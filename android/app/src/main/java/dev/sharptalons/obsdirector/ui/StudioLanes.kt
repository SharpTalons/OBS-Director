package dev.sharptalons.obsdirector.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.core.Layers
import dev.sharptalons.obsdirector.core.StudioLayerKind
import dev.sharptalons.obsdirector.core.StudioProject

/** The timeline's groups, top to bottom; each is one type of layer, and its name is what a layer is called. */
internal enum class LaneGroup(val title: String) { TEXT("Text"), PICTURE("Video"), AUDIO("Audio") }

/**
 * A lane of the timeline: where it starts under the ruler and how much room it takes. [key]: an audio lane's source
 * ([Layers.MUSIC] the song), else the lane's id ([Layers.laneId]). [number] counts within its type from the picture
 * outwards; a [hint] is the thin row that adds the first one, and has none.
 */
internal data class StudioLane(val kind: StudioLayerKind, val top: Dp, val height: Dp, val group: LaneGroup, val key: String, val number: Int = 0) {
    val hint: Boolean get() = number == 0
    /** "Audio 2", "Text 1", "Video 1" */
    val label: String get() = "${group.title} $number"
}

internal val LANE_GAP = 4.dp
internal val GROUP_GAP = 10.dp
private val HINT = 32.dp

/** A lane is 40 dp (its head is touched over the gap too), and as tall as the words on its blocks need. */
private fun laneHeight(kind: StudioLayerKind, fontScale: Float): Dp = maxOf(TimelineMetrics.laneHeight(kind).value, 17 * fontScale + 6).dp

/**
 * The lanes of [p]'s timeline. Text on top (the highest number first, 1 next to the picture: the captions), then the
 * pictures (1, the video row, at the bottom of them), then the sounds counting downwards: the clip's own, each added
 * video's, the song. An empty one isn't shown.
 */
internal fun studioRows(p: StudioProject, captions: Boolean = false, fontScale: Float = 1f, languages: List<String> = emptyList()): List<StudioLane> {
    val video = p.kind == StudioProject.VIDEO
    val layers = p.layers.ifEmpty { defaultLayers() }
    fun of(kind: StudioLayerKind) = layers.filter { it.kind == kind }.map { kind to Layers.laneId(it) }

    // top to bottom, each group's lanes; the text and the pictures count upwards from the bottom
    val text = (if (p.words.isEmpty()) emptyList() else of(StudioLayerKind.WORDS)) +
        // each second language a layer of its own, counted up from the captions
        languages.reversed().map { StudioLayerKind.CAPTIONS to Layers.languageLane(it) } +
        listOfNotNull((StudioLayerKind.CAPTIONS to Layers.CAPTIONS_LANE).takeIf { captions })
    val pictures = (if (p.photos.isEmpty() && p.shots.isEmpty()) emptyList() else of(StudioLayerKind.PHOTOS)) +
        if (video) of(StudioLayerKind.VIDEO) else emptyList()
    val sounds = (if (of(StudioLayerKind.VIDEO_SOUND).isEmpty()) emptyList()
        else Layers.soundKeys(p).filter { it != Layers.MUSIC }.map { StudioLayerKind.VIDEO_SOUND to it }) +
        (if (p.music == null) emptyList() else of(StudioLayerKind.MUSIC).map { StudioLayerKind.MUSIC to Layers.MUSIC })
    // the thin rows that add a first one
    val textHint = StudioLayerKind.WORDS.takeIf { p.words.isEmpty() && of(it).isNotEmpty() }
    val soundHint = StudioLayerKind.MUSIC.takeIf { p.music == null && of(it).isNotEmpty() }

    val out = ArrayList<StudioLane>()
    var top = 0.dp
    var group: LaneGroup? = null
    fun add(to: LaneGroup, kind: StudioLayerKind, key: String, number: Int) {
        if (out.isNotEmpty()) top += if (group == to) LANE_GAP else GROUP_GAP
        group = to
        val h = if (number == 0) HINT else laneHeight(kind, fontScale)
        out += StudioLane(kind, top, h, to, key, number)
        top += h
    }
    textHint?.let { add(LaneGroup.TEXT, it, "", 0) }
    text.forEachIndexed { i, (kind, key) -> add(LaneGroup.TEXT, kind, key, text.size - i) }
    pictures.forEachIndexed { i, (kind, key) -> add(LaneGroup.PICTURE, kind, key, pictures.size - i) }
    sounds.forEachIndexed { i, (kind, key) -> add(LaneGroup.AUDIO, kind, key, i + 1) }
    soundHint?.let { add(LaneGroup.AUDIO, it, "", 0) }
    return out
}

/** How far the lanes reach. */
internal fun lanesEnd(rows: List<StudioLane>): Dp = rows.lastOrNull()?.let { it.top + it.height + if (it.hint) GROUP_GAP else LANE_GAP } ?: 0.dp

/** How tall the timeline wants to be for [p]'s lanes (it scrolls when it gets less). */
internal fun studioTimelineHeight(p: StudioProject, captions: Boolean = false, fontScale: Float = 1f, languages: List<String> = emptyList()) =
    TimelineMetrics.RULER + lanesEnd(studioRows(p, captions, fontScale, languages))

/** How wide the lanes' heads are: an icon and a number. */
internal val HEAD_WIDTH = 52.dp
