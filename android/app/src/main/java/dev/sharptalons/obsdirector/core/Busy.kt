package dev.sharptalons.obsdirector.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Actions that take a moment (cutting a clip to share it, writing the log). While one runs, its
 * button shows that it's working, and tapping it again does nothing.
 */
object Busy {
    private val running = MutableStateFlow<Set<String>>(emptySet())
    val now: StateFlow<Set<String>> get() = running

    /** Runs [block] as [key], unless [key] is already running. */
    fun launch(scope: CoroutineScope, key: String, block: suspend () -> Unit) {
        if (key in running.value) return
        running.update { it + key }
        scope.launch { block() }.invokeOnCompletion { running.update { it - key } }
    }
}
