package dev.sharptalons.obsdirector.core

/** How a clip's captions came to be wanted. [FORCED]: "Generate now", which monitoring doesn't hold back either. */
internal enum class CaptionHow { AUTOMATIC, ASKED, FORCED }

/** The phone as it is now, as far as generating captions goes. */
internal data class CaptionNow(
    val monitoring: Boolean = false,
    /** a video being made, or a lot of sound being made ready to share */
    val exporting: Boolean = false,
    val playing: Boolean = false,
    val videoComing: Boolean = false,
    val powerSave: Boolean = false,
    val battery: Int = 100,
    val charging: Boolean = true,
    /** small work: a share, saving the log */
    val busy: Boolean = false,
    val rescue: Boolean = false,
    /** Android says memory is low */
    val lowMemory: Boolean = false,
    val freeBytes: Long = Long.MAX_VALUE,
)

internal enum class CaptionHoldKind { LOADING, MONITORING, EXPORT, OTHER, PLAYING, VIDEO, POWER, BATTERY, BUSY, RESCUE, MEMORY, AUDIO }

/** Why a wanted clip isn't being generated; [canForce]: "Generate now" would change that. */
internal data class CaptionHold(val kind: CaptionHoldKind, val why: String, val canForce: Boolean = false)

/** free memory wanted before the model is loaded: by itself, and when asked (its peak is about 640 MB) */
internal const val CAPTIONS_ROOM = 1_000_000_000L
internal const val CAPTIONS_ROOM_ASKED = 700_000_000L

private const val CAPTIONS_POWER = "Waiting: power saving is on"
private const val CAPTIONS_MEMORY = "Waiting for free memory. Close other apps, then tap Generate now."
/** the reasons whose end nobody tells: looked at again while a clip waits for one */
internal val CAPTIONS_UNTOLD = setOf(CAPTIONS_POWER, CAPTIONS_MEMORY)

/**
 * The first true reason a clip waits; null: nothing holds it. [other]: the words for waiting behind another clip;
 * [memoryRefused]: a load didn't work, or Android asked for memory a moment ago; [needsRoom]: the model isn't in memory
 * yet; [noAudio]: its sound isn't on this phone.
 */
internal fun captionHold(how: CaptionHow, now: CaptionNow, loaded: Boolean = true, other: String? = null,
                         memoryRefused: Boolean = false, needsRoom: Boolean = true, noAudio: Boolean = false): CaptionHold? {
    val auto = how == CaptionHow.AUTOMATIC
    fun hold(kind: CaptionHoldKind, why: String, canForce: Boolean = false) = CaptionHold(kind, why, canForce)
    return when {
        !loaded -> hold(CaptionHoldKind.LOADING, "Waiting for the clips to load")
        now.monitoring && how != CaptionHow.FORCED -> hold(CaptionHoldKind.MONITORING, "Waiting until you stop monitoring", true)
        now.exporting -> hold(CaptionHoldKind.EXPORT, "Waiting for the export to finish")
        other != null -> hold(CaptionHoldKind.OTHER, other)
        auto && now.playing -> hold(CaptionHoldKind.PLAYING, "Waiting for the clip to stop playing", true)
        auto && now.videoComing -> hold(CaptionHoldKind.VIDEO, "Waiting for a video to arrive", true)
        auto && now.powerSave -> hold(CaptionHoldKind.POWER, CAPTIONS_POWER, true)
        !now.charging && now.battery < 5 -> hold(CaptionHoldKind.BATTERY, "Waiting: battery under 5%. Charge the phone.")
        auto && !now.charging && now.battery < 15 -> hold(CaptionHoldKind.BATTERY, "Waiting: battery under 15%", true)
        auto && now.busy -> hold(CaptionHoldKind.BUSY, "Waiting for a file to be made ready", true)
        auto && now.rescue -> hold(CaptionHoldKind.RESCUE, "Waiting for the clip list to be checked", true)
        memoryRefused || needsRoom && (now.lowMemory || now.freeBytes < if (auto) CAPTIONS_ROOM else CAPTIONS_ROOM_ASKED) ->
            hold(CaptionHoldKind.MEMORY, CAPTIONS_MEMORY, true)
        noAudio -> hold(CaptionHoldKind.AUDIO, "Its audio isn't on this phone. Captions start when it arrives.")
        else -> null
    }
}
