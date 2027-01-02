package dev.sharptalons.obsdirector.core

import kotlinx.serialization.Serializable

/** One word of a caption, in the same times as its clip (session time). [sure]: how sure the listener was, 0..1. */
@Serializable
data class CaptionWord(val text: String, val fromMs: Long, val toMs: Long, val sure: Float = 1f) {
    val unsure: Boolean get() = sure < UNSURE
    companion object { const val UNSURE = 0.5f }
}

/** One line of captions. [edited]: the person changed it, so making captions again never touches it. */
@Serializable
data class CaptionLine(val id: String, val fromMs: Long, val toMs: Long, val words: List<CaptionWord>, val edited: Boolean = false) {
    val text: String get() = words.joinToString(" ") { it.text }
}

/**
 * A clip's captions. Kept in session time, so a cut (Edit audio, Tighten, Undo) only changes which of them show. [fromMs]..[toMs]:
 * the sound they were made from; a clip that grew past it needs only the new stretch.
 */
@Serializable
data class Captions(val clip: String, val language: String, val fromMs: Long, val toMs: Long, val lines: List<CaptionLine>, val madeAt: Long = 0,
    /** the person changed them (also by removing lines) since they were written */
    val byHand: Boolean = false,
    /** while being written again as asked: the lines whose "edited" mark was taken off (null: none asked), when the
     * captions then there were made, and [byHand] as it was: put back if the writing fails */
    val letGo: List<String>? = null, val letGoAt: Long = 0, val letGoByHand: Boolean = false,
    /** the second captions: the same lines in other languages */
    val tracks: List<CaptionTrack> = emptyList()) {
    val toCheck: Int get() = lines.sumOf { l -> l.words.count { it.unsure } }
}

/** Where a clip's captions are. */
sealed interface CaptionState {
    /** captions are off, or this phone can't make them */
    data object Off : CaptionState
    /** on, but the one download isn't here yet; [percent] while it comes */
    data class NoModel(val percent: Int? = null, val why: String? = null) : CaptionState
    /** wanted, not being generated yet: [why]; [canForce]: "Generate now" is offered; [asked]: the person asked for this one */
    data class Waiting(val why: String, val canForce: Boolean = false, val asked: Boolean = false) : CaptionState
    /** [percent] null: getting ready */
    data class Making(val percent: Int?, val asked: Boolean = false) : CaptionState
    data class Ready(val captions: Captions) : CaptionState
    /** it was listened to and nobody speaks */
    data object NoSpeech : CaptionState
    data class Failed(val why: String) : CaptionState
}
