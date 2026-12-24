package dev.sharptalons.obsdirector.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.first
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

/**
 * Hold to speak a note; release and the phone's speech recognizer turns it into text.
 * [onStatus] gets short status lines ("Listening…", "Voice note turned into text").
 *
 * The same rule as the hold keys (Components.kt): nothing may happen after the finger has gone, however the hold ended.
 * Let go before the phone is listening, or the hold torn down (the key leaving the screen, a cancelled touch), and the
 * recognizer is cancelled: no text, no "Listening…", nothing later. Only a release while it listens finishes the words.
 */
/**
 * Whether words are still on their way from a hold that has ended (the finger lifted while the phone listened): Save, Next
 * and Send wait for them with [words] rather than going without them.
 */
class VoiceHold {
    var finishing by mutableStateOf(false)
        internal set
    /** Waits until the words have come (or [maxMs] has passed). */
    suspend fun words(maxMs: Long = 1500) {
        kotlinx.coroutines.withTimeoutOrNull(maxMs) { androidx.compose.runtime.snapshotFlow { finishing }.first { !it } }
        finishing = false
    }
}

@Composable
fun VoiceButton(onText: (String) -> Unit, onStatus: (String) -> Unit, label: String = "Hold to speak a note",
                done: String = "Voice note turned into text. Edit it if a word is off.", outlined: Boolean = true, voiceHold: VoiceHold? = null) {
    val context = LocalContext.current
    val text by rememberUpdatedState(onText)
    val status by rememberUpdatedState(onStatus)
    var active by remember { mutableStateOf(false) }
    // which hold the recognizer's answers belong to: an answer for an earlier, ended hold is dropped
    var hold by remember { mutableIntStateOf(0) }
    var ready by remember { mutableStateOf(false) }
    val available = remember { SpeechRecognizer.isRecognitionAvailable(context) }
    val recognizer = remember { if (available) SpeechRecognizer.createSpeechRecognizer(context) else null }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        status(if (ok) "Microphone allowed. Hold the mic to speak." else "Voice notes need the microphone permission.")
    }
    DisposableEffect(recognizer) { onDispose { voiceHold?.finishing = false; recognizer?.destroy() } }

    /** Starts listening for a new hold; false when it can't (no recognizer, or the microphone is being asked for). */
    fun listen(): Boolean {
        val r = recognizer ?: run { status("Speech recognition isn't available on this phone."); return false }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            askMic.launch(Manifest.permission.RECORD_AUDIO); return false
        }
        val mine = ++hold
        ready = false
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { if (mine == hold && active) { ready = true; status("Listening… release to finish") } }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) { if (mine != hold) return; active = false; voiceHold?.finishing = false; status("Didn't catch that. Hold the mic and try again.") }
            override fun onResults(results: Bundle?) {
                if (mine != hold) return
                active = false
                // the words first, then "finished", so whoever waits finds them in place
                val said0 = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!said0.isNullOrBlank()) text(said0)
                voiceHold?.finishing = false
                if (!said0.isNullOrBlank()) { status(done); return }
                status("Didn't catch that. Hold the mic and try again.")
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        })
        active = true
        return true
    }

    /** The hold is over without words to finish: whatever the recognizer says later is dropped. */
    fun drop() { hold++; ready = false; active = false; voiceHold?.finishing = false; runCatching { recognizer?.cancel() } }

    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (active) T.negative else Color.Transparent)
            .border(1.dp, if (active) T.negative else if (outlined) T.control else Color.Transparent, CircleShape)
            // TalkBack can't hold: for it the mic is a button that starts listening, and a second tap stops it
            .semantics {
                role = Role.Button
                stateDescription = if (active) "Listening" else ""
                onClick(if (active) "Stop listening" else "Speak a note") { if (active) { voiceHold?.finishing = true; recognizer?.stopListening() } else listen(); true }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    val started = listen()
                    var released = false
                    try {
                        released = waitForUpOrCancellation() != null
                    } finally {
                        // the hold ends with the finger: a release while listening finishes the words; anything else drops them
                        if (started) when {
                            released && ready -> { voiceHold?.finishing = true; recognizer?.stopListening() }
                            released -> { drop(); status("Hold the mic while you speak, and let go when you've finished.") }
                            else -> drop()
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Outlined.Mic, label, tint = if (active) T.onRec else if (outlined) T.text else T.text2, modifier = Modifier.size(if (outlined) 18.dp else 22.dp)) }
}
