package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.CaptionEdits
import dev.sharptalons.obsdirector.core.CaptionMaker
import dev.sharptalons.obsdirector.core.CaptionModel
import dev.sharptalons.obsdirector.core.CaptionNative
import dev.sharptalons.obsdirector.core.CaptionSettings
import dev.sharptalons.obsdirector.core.CaptionState
import dev.sharptalons.obsdirector.core.CaptionStore
import dev.sharptalons.obsdirector.core.Captions
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.playing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the card's one key does. */
internal enum class CaptionAct { EDIT, SETUP, AGAIN, GENERATE, REGENERATE, NOW, CANCEL }

/** What the captions card says: its title (green when they are ready), the line under it, and its key. */
internal data class CaptionCardWords(val title: String, val line: String, val key: String? = null, val act: CaptionAct? = null, val ready: Boolean = false)

private fun counted(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"

/** The person removed every line: that isn't "nobody speaks". */
internal fun removedAll(c: Captions?): Boolean = c != null && c.lines.isEmpty() && c.byHand

/** "Generate again" over what was changed by hand: nothing of it is held back, and what there was is kept for Undo. */
internal object CaptionRewrite {
    val before = HashMap<String, Captions>()

    /**
     * How a generating that was asked for went, as [state] has it: one that failed, or came back with no words at all, leaves
     * the person's corrections as safe as they were.
     */
    fun settle(clipId: String, state: CaptionState) {
        val was = before[clipId]
        var asItWas = false
        // read and written in one step: a translation stored meanwhile isn't lost
        CaptionStore.change(clipId) { now ->
            when {
                now == null -> null
                state is CaptionState.Failed && CaptionEdits.writingAgain(now) -> { before.remove(clipId); CaptionEdits.takeBack(now) }
                was != null && now.madeAt > was.madeAt && now.lines.isEmpty() && was.lines.isNotEmpty() -> {
                    before.remove(clipId)
                    asItWas = true
                    was.copy(madeAt = now.madeAt)
                }
                else -> null
            }
        }
        if (asItWas) Director.toast("No speech found. Your captions are as they were.")
    }

    fun ask(clipId: String) {
        CaptionStore.change(clipId) { now -> now?.let { before[clipId] = it; CaptionEdits.release(it) } }
        CaptionMaker.again(clipId)
    }
}

/** The card for [state] of [clip]; null: no card. [able]: this phone can generate captions; [removed]: see [removedAll]. */
internal fun captionCard(state: CaptionState, clip: Clip, able: Boolean, removed: Boolean = false): CaptionCardWords? = when (state) {
    is CaptionState.Ready -> {
        val lines = state.captions.playing(clip)
        val unsure = lines.sumOf { l -> l.words.count { it.unsure } }
        CaptionCardWords("Captions ready", counted(lines.size, "line") + if (unsure > 0) " · ${counted(unsure, "word")} to check" else "",
            if (unsure > 0) "Check" else "Edit", CaptionAct.EDIT, ready = true)
    }
    is CaptionState.Waiting -> CaptionCardWords("Captions", state.why, if (state.canForce) "Generate now" else if (state.asked) "Cancel" else null,
        if (state.canForce) CaptionAct.NOW else if (state.asked) CaptionAct.CANCEL else null)
    is CaptionState.Making -> CaptionCardWords("Generating captions", state.percent?.let { "$it%" } ?: "Getting ready",
        if (state.asked) "Cancel" else null, if (state.asked) CaptionAct.CANCEL else null)
    is CaptionState.NoModel -> CaptionCardWords("Captions",
        state.percent?.let { "Downloading $it%" } ?: state.why ?: "One download, ${CaptionModel.SIZE}, then it works offline",
        if (state.percent != null) "Open" else "Set up", CaptionAct.SETUP)
    CaptionState.NoSpeech -> if (removed) CaptionCardWords("Captions", "You removed all the captions", "Generate again", CaptionAct.REGENERATE)
        else CaptionCardWords("Captions", "No speech found", "Try again", CaptionAct.AGAIN)
    // a phone that can't run them at all: trying again can't help
    is CaptionState.Failed -> if (state.why == CaptionNative.CANT_RUN) CaptionCardWords("Captions", state.why)
        else CaptionCardWords("Captions", state.why, "Try again", CaptionAct.AGAIN)
    CaptionState.Off -> if (able) CaptionCardWords("Captions", "Turn what is said into captions", "Generate", CaptionAct.GENERATE) else null
}

/** The clip's captions as they are now, and what its card says of them. */
@Composable
internal fun rememberCaptionCard(r: Recording, c: Clip): CaptionCardWords? {
    val states by CaptionMaker.states.collectAsState()
    val store by CaptionStore.all.collectAsState()
    val on by CaptionSettings.on.collectAsState()
    val model by CaptionModel.now.collectAsState()
    return remember(states, store, on, model, r, c) { captionCard(CaptionMaker.state(r, c), c, CaptionNative.supported, removedAll(CaptionStore.of(c.id))) }
}

/** What the key does; [setup] shows the sheet with the one download. */
internal fun captionDo(act: CaptionAct, r: Recording, c: Clip, setup: () -> Unit) {
    when (act) {
        CaptionAct.EDIT -> CaptionsEditing.open(r, c)
        CaptionAct.SETUP -> setup()
        CaptionAct.AGAIN -> { CaptionStore.change(c.id) { it?.takeIf(CaptionEdits::writingAgain)?.let(CaptionEdits::takeBack) }; CaptionMaker.again(c.id) }
        CaptionAct.REGENERATE -> { CaptionRewrite.ask(c.id); if (!CaptionModel.stateFor(CaptionSettings.language.value).ready) setup() }
        CaptionAct.NOW -> CaptionMaker.force(c.id)
        CaptionAct.CANCEL -> { CaptionRewrite.before.remove(c.id); CaptionMaker.cancel(c.id) }
        // asked for now, so it is generated as soon as the download is here
        CaptionAct.GENERATE -> { CaptionMaker.again(c.id); if (!CaptionModel.stateFor(CaptionSettings.language.value).ready) setup() }
    }
}

/** The clip page's captions card: nothing for a clip with no sound, or a phone that can't generate them. */
@Composable
internal fun CaptionsCard(r: Recording, c: Clip) {
    val words = rememberCaptionCard(r, c) ?: return
    val silent by produceState(false, r, c) { value = withContext(Dispatchers.IO) { noSound(r, c) } }
    if (silent) return
    var setup by remember { mutableStateOf(false) }
    CaptionCardView(words) { words.act?.let { act -> captionDo(act, r, c) { setup = true } } }
    // each second language that isn't done, in the words the other pages use
    val all by CaptionStore.all.collectAsState()
    all[c.id]?.let { captions -> captions.tracks.forEach { TrackNotice(captions, it.lang, named = true) } }
    if (setup) CaptionSetupSheet { setup = false }
}

/** Icon, title and line, one key; with large text the key goes under the words. */
@Composable
internal fun CaptionCardView(k: CaptionCardWords, onKey: () -> Unit) {
    val big = bigText()
    Column(Modifier.fillMaxWidth().testTag("captionsCard").clip(RoundedCornerShape(24.dp)).background(T.surface).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(T.secondaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Subtitles, null, tint = T.onSecondaryContainer)
            }
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
                Text(k.title, style = Type.bodyLarge.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = if (k.ready) T.positive else T.text))
                Text(k.line, style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"))
            }
            if (k.key != null && !big) PagePill(k.key, onClick = onKey)
        }
        if (k.key != null && big) Box(Modifier.align(Alignment.End)) { PagePill(k.key, onClick = onKey) }
    }
}
