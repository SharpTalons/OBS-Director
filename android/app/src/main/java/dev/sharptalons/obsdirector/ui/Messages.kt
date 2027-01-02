package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.core.Director

/**
 * Which window speaks the app's short messages ([Director.toast]). A full screen editor or a sheet is a window of its own over
 * the app's, so what the app's frame shows lies behind it: each such window hosts [Messages], and only the last to open speaks.
 */
internal object MessageWindows {
    private val open = mutableStateListOf<Any>()
    fun opened(window: Any) { open += window }
    fun closed(window: Any) { open -= window }
    /** whether [window] is in front; null is the app's own frame */
    fun inFront(window: Any?): Boolean = window === open.lastOrNull()
    /** the last message with somewhere to go that a window has shown: the next window doesn't say it over again */
    var shown: String? = null
}

/**
 * Says each message into [host] while this window is in front. [window] is null for the app's own frame, the only one that can
 * go where a message leads ([onOpen]): elsewhere such a message is shown without its Open key and kept for the app's frame.
 */
@Composable
internal fun SayMessages(host: SnackbarHostState, window: Any?, onOpen: ((String) -> Unit)? = null) {
    if (window != null) DisposableEffect(window) { MessageWindows.opened(window); onDispose { MessageWindows.closed(window) } }
    val toast by Director.toast.collectAsState()
    val front = MessageWindows.inFront(window)
    LaunchedEffect(toast, front) {
        val t = toast ?: return@LaunchedEffect
        if (!front) return@LaunchedEffect
        host.currentSnackbarData?.dismiss()
        val open = Director.toastOpen
        if (onOpen == null && open != null) {
            if (MessageWindows.shown != t) { MessageWindows.shown = t; host.showSnackbar(t) }
            return@LaunchedEffect
        }
        val action = Director.toastAction
        val label = action?.first ?: if (open != null) "Open" else null
        val answer = if (label == null) host.showSnackbar(t) else host.showSnackbar(t, actionLabel = label, duration = SnackbarDuration.Long)
        Director.clearToast()
        MessageWindows.shown = null
        if (answer == SnackbarResult.ActionPerformed) { if (action != null) action.second() else if (open != null) onOpen?.invoke(open) }
    }
}

/** The message itself, as every window draws it. */
@Composable
internal fun MessageHost(host: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(host, modifier.padding(12.dp).widthIn(max = 560.dp)) { data ->
        if (data.visuals.message == Director.EMPTY_REMOVED) Snackbar(containerColor = T.inverseSurface, contentColor = T.inverseOnSurface,
            shape = RoundedCornerShape(16.dp)) { EmptyRemovedWords(data.visuals.message) }
        else Snackbar(data, containerColor = T.inverseSurface, contentColor = T.inverseOnSurface, shape = RoundedCornerShape(8.dp))
    }
}

/** A window's own messages: put it inside each window over the app's, where the words are to lie. */
@Composable
internal fun Messages(modifier: Modifier = Modifier, host: SnackbarHostState = remember { SnackbarHostState() }) {
    SayMessages(host, window = remember { Any() })
    MessageHost(host, modifier)
}
