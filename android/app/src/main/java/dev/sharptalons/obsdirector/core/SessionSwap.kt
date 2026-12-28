package dev.sharptalons.obsdirector.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Puts OBS's sound into a session where OBS was recording: the session stays one continuous sound, from the moment the phone
 * connected to the moment it left.
 */
object SessionSwap {
    /** Where a session's swap is. A session that isn't in [states] has nothing going on. */
    sealed interface State {
        /** its OBS sound is here, and the swap starts once the session has ended */
        data object AfterSession : State
        /** the new sound is being made, 0..100 */
        data class Working(val percent: Int) : State
        /** not enough room on the phone: [needMb] more is needed */
        data class NoRoom(val needMb: Long) : State
        /** [files] couldn't be put in: those parts keep the phone's sound, and the copies stay for another try */
        data class Failed(val files: List<String>, val why: String) : State
    }

    internal val state = MutableStateFlow<Map<String, State>>(emptyMap())
    /** by session ([Recording.file]) */
    val states: StateFlow<Map<String, State>> get() = state

    /** Tries session [file] again after [State.Failed] or [State.NoRoom]. */
    fun retry(file: String) { state.value = state.value - file }
}
