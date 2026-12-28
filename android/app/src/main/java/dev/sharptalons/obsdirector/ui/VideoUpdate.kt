package dev.sharptalons.obsdirector.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import dev.sharptalons.obsdirector.core.Booth
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Recording
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Update, from the clip's page, its row or its ⋮: the PC extracts the clip again as it is now, and the new video takes the
 * place of the phone's by itself. One with work from Clip Studio on it is asked about first.
 */
internal object VideoUpdate {
    data class Ask(val r: Recording, val c: Clip, val video: PhoneVideo)

    private val state = MutableStateFlow<Ask?>(null)
    val asking: StateFlow<Ask?> get() = state

    fun tap(r: Recording, c: Clip) {
        val video = clipVideo(r, c, PhoneVideos.videos.value) ?: return
        if (Director.link.value != LinkState.CONNECTED) Director.toast("Connect to the PC first.")
        else if (video.additions.isNotEmpty() || hasOwnWork(video)) state.value = Ask(r, c, video)
        else go(r, c, video)
    }

    fun go(r: Recording, c: Clip, video: PhoneVideo) {
        dismiss()
        val file = r.homeFile(c) ?: video.obsFile
        val inFile = r.partIn(file, c) ?: return Director.toast("This clip isn't in an OBS recording.")
        val official = Booth.lists.value[file]?.firstOrNull { it.id == c.id }?.state == "official"
        Booth.requestVideo(file, c.id, inFile, personal = !official, update = video)
    }

    fun dismiss() { state.value = null }

    /** What the question says of video [v]. */
    fun words(v: PhoneVideo): String = "The new video comes without what you added in Clip Studio" +
        (if (v.additions.isEmpty()) "" else v.additions.joinToString(", ", " (", ")")) +
        ". Your work is kept in Clip Studio: save it there to put it on the new video."
}

@Composable
internal fun VideoUpdateAsk() {
    val asking by VideoUpdate.asking.collectAsState()
    val ask = asking ?: return
    BoxSheet("Update the video?", null, onClose = { VideoUpdate.dismiss() }, main = BoxKey("Update") { VideoUpdate.go(ask.r, ask.c, ask.video) },
        second = BoxKey("Cancel") { VideoUpdate.dismiss() }) {
        Text(VideoUpdate.words(ask.video), style = Type.body.copy(color = T.text2))
    }
}
