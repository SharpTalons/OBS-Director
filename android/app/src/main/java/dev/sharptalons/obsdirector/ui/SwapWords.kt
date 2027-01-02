package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ObsRecordingSync
import dev.sharptalons.obsdirector.core.ObsSpan
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.SessionSwap
import dev.sharptalons.obsdirector.core.Sync

/*
 * What the app says about OBS's sound going into a session: the card's and page's one quiet line, a clip's line, the
 * player's word for its sound, and the stretches that are OBS's.
 */

/** What the line's button does, for every recording of the session it is about. */
internal enum class SwapAct(val label: String) { SYNC("Sync"), CANCEL("Cancel"), RETRY("Try again") }

/** One quiet line: what is, what can be done, how far it is (0..1), and whether it is something that went wrong. */
internal data class SwapLine(val words: String, val act: SwapAct? = null, val progress: Float? = null, val wrong: Boolean = false)

private const val IN_WHEN_ENDED = "OBS's sound goes in when this session ends"
private const val NO_LINE_UP = "Couldn't line up OBS's sound, so it keeps the phone's"

private val COMING = setOf(Sync.WANTED, Sync.WAITING_PC, Sync.FETCHING, Sync.VERIFYING)

/**
 * Session [r]'s line, from its recordings' syncs and then its swap; null when OBS recorded none of it. [recording]: the file
 * OBS is making now; [paused]: why copying waits. A session's length is [lengthMs].
 */
internal fun swapLine(r: Recording, lengthMs: Long, syncs: Map<String, ObsRecordingSync>, swap: SessionSwap.State?, connected: Boolean,
                      paused: String?, recording: String?): SwapLine? {
    val spans = r.obs
    if (spans.isEmpty()) return null
    val waiting = spans.filter { !it.swapped }.map { it.file }.distinct()
    val coming = waiting.mapNotNull { syncs[it] }.filter { it.state in COMING }
    if (coming.isNotEmpty()) {
        if (coming.all { it.file == recording }) return SwapLine(IN_WHEN_ENDED, SwapAct.CANCEL)
        val done = coming.sumOf { it.bytesDone }; val total = coming.sumOf { it.bytesTotal }
        val f = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
        val words = when {
            coming.all { it.state == Sync.VERIFYING } -> "Checking the copy…"
            coming.all { it.state == Sync.WAITING_PC || it.token.isEmpty() } -> "Waiting for the PC"
            !connected -> "Gets OBS's sound when the PC is back"
            paused == "listening" -> "Paused while you listen"
            paused == "dropout" -> "Paused for the live sound"
            else -> "Getting OBS's sound… ${(f * 100).toInt()}%"
        }
        return SwapLine(words, SwapAct.CANCEL, progress = f)
    }
    val lost = waiting.mapNotNull { syncs[it] }.firstOrNull { it.state == Sync.FAILED || it.state == Sync.GONE }
    if (lost != null) return SwapLine(if (lost.state == Sync.GONE) "The PC no longer has OBS's sound" else "Couldn't get OBS's sound", SwapAct.RETRY, wrong = true)
    if (waiting.isNotEmpty()) when (swap) {
        is SessionSwap.State.Working -> return SwapLine("Putting in OBS's sound… ${swap.percent}%", progress = swap.percent / 100f)
        is SessionSwap.State.NoRoom -> return SwapLine("Not enough room: free ${swap.needMb} MB", SwapAct.RETRY, wrong = true)
        is SessionSwap.State.Failed -> return SwapLine(NO_LINE_UP, SwapAct.RETRY, wrong = true)
        SessionSwap.State.AfterSession -> return SwapLine(IN_WHEN_ENDED)
        null -> {}
    }
    if (waiting.isEmpty()) return SwapLine(inWords(spans, lengthMs))
    val here = waiting.filter { syncs[it]?.let { s -> s.state == Sync.SYNCED || s.takenIn } == true }
    if (spans.any { !it.swapped && it.alignFailed && it.file in here }) return SwapLine(NO_LINE_UP, SwapAct.RETRY, wrong = true)
    if (here.any { syncs[it]?.let { s -> s.state == Sync.SYNCED && !s.trackMatchesLive } == true })
        return SwapLine("OBS's copy isn't the mix you hear, so it keeps the phone's")
    if (here.size == waiting.size) return SwapLine(if (r.live) IN_WHEN_ENDED else "OBS's sound is on this phone")
    if (spans.any { it.swapped }) return SwapLine(inWords(spans, lengthMs), SwapAct.SYNC)
    return SwapLine("OBS's sound is on the PC", SwapAct.SYNC)
}

/** "OBS's sound is in", or with how much of the session when it is only part. */
private fun inWords(spans: List<ObsSpan>, lengthMs: Long): String {
    val inMs = spans.filter { it.swapped }.sumOf { (minOf(it.toMs, lengthMs) - it.fromMs).coerceAtLeast(0) }
    return if (lengthMs - inMs < 60_000) "OBS's sound is in"
    else "OBS's sound is in for ${maxOf(1, (inMs + 30_000) / 60_000)} of ${(lengthMs + 30_000) / 60_000} min"
}

/** Clip [c]'s sound: all in swapped stretches, partly, or none. A clip repaired before the swap has OBS's sound too. */
private enum class Whose { OBS, BOTH, PHONE }

private fun whose(r: Recording, c: Clip): Whose {
    if (c.audioSource == "obs" && c.repairedFile.isNotEmpty()) return Whose.OBS
    var inMs = 0L
    for ((from, to) in c.keptParts()) for (s in r.obs) if (s.swapped) inMs += (minOf(to, s.toMs) - maxOf(from, s.fromMs)).coerceAtLeast(0)
    // under a second is only the seams between two stretches
    return when { inMs <= 0 -> Whose.PHONE; c.keptMs - inMs < 1000 -> Whose.OBS; else -> Whose.BOTH }
}

/** The line about clip [c]'s own part of session [r]; null when OBS recorded none of it. */
internal fun clipSoundLine(r: Recording, c: Clip, syncs: Map<String, ObsRecordingSync>, swap: SessionSwap.State?, connected: Boolean,
                           paused: String?, recording: String?): SwapLine? {
    val whose = whose(r, c)
    if (whose == Whose.OBS) return SwapLine("OBS's sound")
    val spans = r.obs.filter { it.fromMs < c.endMs && it.toMs > c.startMs }
    if (spans.isEmpty()) return null
    val line = swapLine(r.copy(obs = spans), r.durationMs, syncs, swap, connected, paused, recording) ?: return null
    val now = if (whose == Whose.BOTH) "OBS and phone sound" else "Phone's sound"
    // without the session's own sound there is nothing for OBS's to go into
    val act = line.act?.takeIf { r.segments.isNotEmpty() }
    return when {
        line.act == SwapAct.SYNC -> SwapLine(now, act)
        line.words == "OBS's sound is on this phone" || spans.all { it.swapped } -> SwapLine(now)
        else -> line.copy(act = act)
    }
}

/** The clip page's clearer words for [line]; the session's page keeps its own. */
internal fun onClipPage(line: SwapLine): SwapLine = line.copy(words = when (line.words) {
    "Phone's sound" -> "Using the phone's sound"
    "OBS's sound" -> "Using OBS's sound"
    "OBS and phone sound" -> "Using OBS's and the phone's sound"
    else -> line.words
})

/** The clip page's word for the key that gets OBS's sound. */
internal fun clipPageKey(act: SwapAct): String = if (act == SwapAct.SYNC) "Get OBS's sound" else act.label

/** The player's word for clip [c]'s sound. */
internal fun soundLabel(r: Recording?, c: Clip): String = when {
    r == null -> if (c.audioSource == "obs" && c.repairedFile.isNotEmpty()) "OBS sound" else "Live sound"
    else -> when (whose(r, c)) { Whose.OBS -> "OBS sound"; Whose.BOTH -> "OBS and phone sound"; Whose.PHONE -> "Live sound" }
}

/** The stretches of session [r] (its own time) that are OBS's sound, ones that meet joined. */
internal fun swappedStretches(r: Recording): List<Pair<Long, Long>> {
    val out = ArrayList<Pair<Long, Long>>()
    for (s in r.obs.filter { it.swapped }.sortedBy { it.fromMs }) {
        val last = out.lastOrNull()
        if (last != null && s.fromMs - last.second < 1000) out[out.lastIndex] = last.first to maxOf(last.second, s.toMs)
        else out += s.fromMs to s.toMs
    }
    return out
}

/** [swappedStretches] in a card's own time, which begins where its kept sound does. */
internal fun shownStretches(s: ListSession): List<Pair<Long, Long>> =
    s.kept?.let(::swappedStretches).orEmpty().map { (a, b) -> a - s.fromMs to b - s.fromMs }

private fun stretchTime(ms: Long) = "%d:%02d:%02d".format(ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60)

/** "OBS sound from 0:12:00 to 1:40:10", for the screen reader; null when none of it is. */
internal fun swappedWords(stretches: List<Pair<Long, Long>>): String? =
    if (stretches.isEmpty()) null else "OBS sound " + stretches.joinToString(" and ") { "from ${stretchTime(it.first)} to ${stretchTime(it.second)}" }

/** What deleting session [r] takes, and what stays: [recordings] is how many OBS recordings it covers. */
internal fun deleteSessionWords(r: Recording, recordings: Int): String {
    val length = (r.shownToMs - r.shownFromMs).coerceAtLeast(0)
    val minutes = maxOf(1, (length + 30_000) / 60_000)
    val stays = when (recordings) {
        0 -> "OBS wasn't recording, so there is no other copy."
        1 -> "The recording stays on the PC."
        else -> "The $recordings recordings stay on the PC."
    }
    val goes = when {
        r.segments.isEmpty() && r.clips.isEmpty() -> return "It has no clips and no sound, so nothing else is lost." + if (recordings > 0) " $stays" else ""
        r.segments.isEmpty() -> "Its ${if (r.clips.size == 1) "1 clip is" else "${r.clips.size} clips are"} deleted from this phone."
        r.clips.isEmpty() -> "Its ${if (minutes == 1L) "1 minute of sound is" else "$minutes minutes of sound are"} deleted from this phone."
        else -> "Its $minutes ${if (minutes == 1L) "minute" else "minutes"} of sound and its ${if (r.clips.size == 1) "1 clip" else "${r.clips.size} clips"} are deleted from this phone."
    }
    return "$goes $stays"
}
