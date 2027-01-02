package dev.sharptalons.obsdirector.ui

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import dev.sharptalons.obsdirector.core.VideoQueue
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.core.pickLength
import dev.sharptalons.obsdirector.core.ownSound
import dev.sharptalons.obsdirector.core.coversHalf
import dev.sharptalons.obsdirector.core.SyncManager
import dev.sharptalons.obsdirector.core.SoundLengths
import dev.sharptalons.obsdirector.core.ClipLists
import dev.sharptalons.obsdirector.audio.ClipPlaylist
import androidx.media3.common.C
import dev.sharptalons.obsdirector.audio.PeaksCache
import dev.sharptalons.obsdirector.core.Outlines
import dev.sharptalons.obsdirector.core.Wave
import dev.sharptalons.obsdirector.core.Booth
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipRepair
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.VideoEdit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * The parts of a session in the Recordings list (0.30, picture 17): its header (name, facts, an exception line, ⋮ and the
 * chevron), its real sound folded or open (Play and the sound with the clips' numbers), the clip list's one line, and the
 * clips as numbered rows with one status line, at most one button and ⋮ for everything else.
 */

/**
 * Where the session's sound is when it isn't on this phone (worked out on Recordings, as its header says it): [line], and the
 * button that saves it ([button], or none while it saves, with [progress]). [here]: the sound is on this phone and plays.
 */
internal data class SessionSound(val here: Boolean, val line: String = "", val button: String? = null, val enabled: Boolean = true,
                                 val progress: Float? = null, val onButton: () -> Unit = {})

/** What the list's sound and numbers do. The list only ever calls these, so the checks can count them; the app never changes them. */
internal object ListDo {
    /** plays OBS recording [file]'s sound from moment [atMs] */
    var playObs: (String, Long) -> Unit = { f, at -> playAacAt(f, at) }
    /** plays a kept session's own sound from moment [atMs] */
    var playKept: (Recording, Long, Long) -> Unit = { r, len, at -> playSessionAt(r, len, at) }
    var stop: () -> Unit = { ClipPlayer.stop() }
    /** pull to refresh: asks the PC again about the open recordings [files]; what to say afterwards, null when all went well */
    var refresh: suspend (List<String>) -> String? = { refreshRecordings(it) }
}

/** Everything the list shows that comes from the PC, asked for again, all together and for 8 s at most. */
private suspend fun refreshRecordings(files: List<String>): String? {
    Director.connectLast()
    // an answer that can't be read counts as none
    val answered = withTimeoutOrNull(8_000) { try {
        Director.link.first { it == LinkState.CONNECTED || it == LinkState.DISCONNECTED }
        if (Director.link.value != LinkState.CONNECTED) return@withTimeoutOrNull false
        withContext(Dispatchers.Default) {
            coroutineScope {
                val recordings = async { SyncManager.reconcile() }
                val booth = async { Booth.refreshAll(files) }
                recordings.await() && booth.await()
            }
        }
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
        dev.sharptalons.obsdirector.core.AppLog.e("refresh", "The PC's answer couldn't be read.", e); false
    } }
    return when {
        Director.link.value != LinkState.CONNECTED -> "Not connected to the PC. This is what's on this phone."
        answered != true -> "The PC didn't answer. Pull down to try again."
        else -> null
    }
}

/**
 * Plays OBS recording [file]'s sound from [atMs] (the live mix is lowered while it plays), or moves to [atMs] if it is
 * playing: the PC's clean copy when it is on the phone, else the phone's own pieces when they are at least half of it.
 */
internal fun playAacAt(file: String, atMs: Long) {
    val key = "aac:$file"
    val s = ClipPlayer.playback.value
    if (s.playing && s.key == key) { ClipPlayer.seek(atMs); if (s.paused) ClipPlayer.resume(); return }
    val ticket = ClipPlayer.reserve(key)
    val recs = ClipStore.recordings.value
    val status = Director.status.value
    val live = status.recActive && status.file == file && Director.link.value == LinkState.CONNECTED
    // the disk is looked at off the main thread; then it plays
    soundScope.launch {
        val found = withContext(dev.sharptalons.obsdirector.audio.PlayPath.dispatcher) {
            val f = Director.aacFile(file)
            val known = ClipLists.length(recs, file)
            if (f.exists()) {
                val (ms, read) = pickLength(SyncManager.trueLength(file), SoundLengths.of(f), known)
                Triple(listOf(ClipPlaylist.Item(f, 0, C.TIME_END_OF_SOURCE, 0)), ms.takeIf { it > 0 } ?: (Long.MAX_VALUE / 4), if (read) f else null)
            } else {
                val length = SyncManager.trueLength(file).takeIf { it > 0 } ?: known
                val own = ownSound(recs, file, ClipStore.sessionsDir)
                if (!live && coversHalf(own, length)) Triple(own, length, null) else null
            }
        }
        if (!ClipPlayer.isCurrent(ticket)) return@launch
        if (found == null) { ClipPlayer.cancel(ticket); Director.toast("The AAC file isn't on this phone."); return@launch }
        val (items, ms, unread) = found
        if (!ClipPlayer.playItems(key, items, 0, ms, atMs.coerceIn(0, ms), ticket)) { Director.toast("Couldn't play the AAC file."); return@launch }
        // its real length, for this time and the next
        if (unread != null) withContext(Dispatchers.IO) { SoundLengths.read(unread) }?.let { ClipPlayer.lengthen(key, it) }
    }
}

private val soundScope = kotlinx.coroutines.MainScope()

/** Plays a session's own saved sound (a session with no OBS recording) from [atMs], or moves to [atMs] if it is playing. */
private fun playSessionAt(r: Recording, lengthMs: Long, atMs: Long) {
    val key = "session:${r.file}"
    val s = ClipPlayer.playback.value
    if (s.playing && s.key == key) { ClipPlayer.seek(r.shownFromMs + atMs); if (s.paused) ClipPlayer.resume(); return }
    // (the card counts from where its kept sound begins, the player in the session's own time)
    val from = r.shownFromMs
    playClip(r, Clip("session", from, from + lengthMs), key, from, from + lengthMs, from + atMs.coerceIn(0, lengthMs))
}

/** The key the player gives a session's sound while it plays: "aac:file" for an OBS recording, "session:entry" for a kept one. */
internal fun soundKey(s: ListSession) = if (s.obs != null) "aac:${s.obs.file}" else "session:${s.id}"

/** The last sessions' sound worked out, the longest unused going first. */
private val sessionPeaks = object : LinkedHashMap<Any, FloatArray>(48, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Any, FloatArray>?) = size > 40
}

/** The session's sound: across OBS recording [o] the loudness the phone kept, else the peaks of its sound on this phone; a kept session's own. Null when none. */
@Composable
internal fun rememberSessionPeaks(s: ListSession, all: List<Recording>, here: Boolean): FloatArray? {
    val context = LocalContext.current
    val o = s.obs
    val tick = if (o?.live == true) rememberTicker(5000) / 5000 else 0L
    // the sound itself: each entry's loudness through its spans of this file (a star or a note doesn't change it)
    val sources = remember(all, o?.file) {
        if (o == null) emptyList() else all.mapNotNull { rec ->
            val spans = rec.obsSpans().filter { it.file == o.file }.map { Triple(it.fromMs, it.toMs, it.obsStartMs) }
            if (spans.isEmpty()) null else rec.file to (rec.envelope to spans)
        }
    }
    val soundKey = sources.map { (f, es) -> Triple(f, System.identityHashCode(es.first), es.second) } to System.identityHashCode(s.kept?.envelope)
    // what was drawn last for this very sound: coming back to the list draws it at once
    val key = listOf(s.id, s.lengthMs, soundKey, here)
    // the kept outline is there in the first frame; loudness is drawn as its square root, as the phone keeps it
    val kept = rememberOutline(if (o == null) Outlines.keptKey(s.id) else if (o.live) null else Outlines.obsKey(o.file))
    val outlines by Outlines.version.collectAsState()
    // a session with silence let go draws only what is kept
    fun shown(p: FloatArray): FloatArray {
        val k = s.kept?.takeIf { it.silence != null } ?: return p
        val all = maxOf(1L, k.durationMs)
        val a = (p.size * k.shownFromMs / all).toInt().coerceIn(0, p.size)
        return p.copyOfRange(a, (p.size * k.shownToMs / all).toInt().coerceIn(a, p.size))
    }
    val first = remember(kept, s.clips, outlines, s.fromMs, s.lengthMs) {
        // (below zero: unknown, drawn as such) a clip that is drawn is drawn in its recording too
        kept?.peaks?.takeIf { p -> p.isNotEmpty() }?.let { p -> withClips(shown(p), s.lengthMs, s.clips.mapNotNull { x ->
            val at = x.inFile?.takeIf { !x.c.unplaced } ?: return@mapNotNull null
            val (from, to) = (if (s.kept != null) s.place(x) else at.startMs to at.endMs) ?: return@mapNotNull null
            Outlines[Outlines.clipKey(x.c.id)]?.let { Loud(it.peaks, from, to - from) }
        }) }?.let { p -> if (kept.sound) p else FloatArray(p.size) { if (p[it] < 0f) p[it] else kotlin.math.sqrt(p[it]) } }
    }
    // the kept outline is the whole story: every source there is, put together
    if (kept != null) return first
    return produceState(synchronized(sessionPeaks) { sessionPeaks[key] }, s.id, s.lengthMs, soundKey, here, tick) {
        value = withContext(Dispatchers.Default) {
            if (o == null) s.kept?.envelope?.toFloatArray()?.let(::shown)?.takeIf { e -> e.any { it > 0f } }
            else {
                val sessions = sources.map { (f, es) -> (Director.liveEnvelope(f) ?: es.first) to es.second }
                fileEnvelope(o.durationMs, sessions)
            }
        }
        value?.let { synchronized(sessionPeaks) { sessionPeaks[key] = it } }
    }.value
}

/** The words in place of session [s]'s waveform (null: [peaks] is drawn). The one still going on has none. */
@Composable
internal fun sessionWaveWords(s: ListSession, peaks: FloatArray?): String? {
    if (s.live) return null
    // (nothing of no length is ever made)
    if (s.lengthMs <= 0) return Wave.NONE.words
    val key = s.obs?.let { Outlines.obsKey(it.file) } ?: Outlines.keptKey(s.id)
    return waveWords(key, peaks)
}

/** The card's line for a session with its own sound: here, or, once it was looked for in vain, not (as its waveform's place says). */
@Composable
internal fun keptSoundWords(s: ListSession): String {
    val made by Outlines.version.collectAsState()
    return remember(made, s.id) { if (Outlines.state(Outlines.keptKey(s.id)) == Wave.NONE) Wave.NONE.words!! else "Sound on this phone" }
}

/** "Kept until Monday 11 January" (null when kept until it is deleted). */
internal fun keptUntilWords(startedAt: Long, days: Int): String =
    if (days > 0) "Sound kept until " + SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date(startedAt + days * 86_400_000L)) else "Sound kept until you delete it"

/** A ring's corners, and the card's inside it. */
private val BOX_CORNER = 28.dp
private val CARD_CORNER = 20.dp
/** how far the card sits inside its ring */
private val BOX_INSET = 8.dp
/** the clear space between two rings under one date */
internal val RING_GAP = 14.dp

private fun cardTop(): Shape = RoundedCornerShape(topStart = CARD_CORNER, topEnd = CARD_CORNER)

/** The bottom corners, on the part that ends a card ([ends]). */
internal fun Modifier.cardEnd(ends: Boolean): Modifier =
    if (ends) clip(RoundedCornerShape(bottomStart = CARD_CORNER, bottomEnd = CARD_CORNER)) else this

/**
 * A date's heading, on the page's ground above its rings: the date in full and, quietly under it, "Today · 2 recordings · 1 clip".
 * Clear space above parts it from the date before ([first]: less, under the search); it keeps close to its own rings.
 */
@Composable
internal fun DayHeading(date: String, facts: String, first: Boolean) {
    Column(Modifier.fillMaxWidth().padding(start = BOX_INSET + CARD_INSET, end = BOX_INSET, top = if (first) 10.dp else 28.dp, bottom = 8.dp)
        .semantics(mergeDescendants = true) { heading() }, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(date, style = Type.title.copy(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold))
        Text(facts, style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"))
    }
}

/**
 * A part of a ringed card between the ring's top and foot: the day's colour, the card's part inside it, and its share of the
 * ring. [opens]: the ring's round top ends in this part.
 */
@Composable
internal fun BoxPart(hue: DayHue, opens: Boolean = false, content: @Composable () -> Unit) {
    val tone = DayTones.of(hue)
    Box(Modifier.fillMaxWidth().background(tone.box).boxRing(tone.bright, opens).padding(horizontal = BOX_INSET)) { content() }
}

/** A card's header with the ring's top over it, in one piece: stuck under the search while the clips scroll, the ring stays whole. */
@Composable
internal fun RingHead(hue: DayHue, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier) {
        RingTop(hue)
        BoxPart(hue, opens = true, content)
    }
}

/**
 * A ring's top: as far above the card as the ring is beside it. The round corners are taller than this part, so the header's
 * part draws the rest of them ([BoxPart]'s opens).
 */
@Composable
private fun RingTop(hue: DayHue) {
    val tone = DayTones.of(hue)
    Spacer(Modifier.fillMaxWidth().height(BOX_INSET).drawBehind {
        drawRect(tone.box)
        clipRect { roundTop(tone.bright, 0f) }
    })
}

/**
 * A ring's foot: its round bottom corners, as far under the card as the ring is beside it. The corners are taller than this
 * foot, so they are drawn up into the card's last part, in the room beside the card.
 */
@Composable
internal fun RingFoot(hue: DayHue) {
    val tone = DayTones.of(hue)
    Spacer(Modifier.fillMaxWidth().height(BOX_INSET).drawBehind {
        drawRect(tone.box)
        val r = CornerRadius(BOX_CORNER.toPx())
        // whole pixels, so the two rings meet with no dim row between them
        val reach = BOX_CORNER.roundToPx().toFloat()
        val side = BOX_INSET.toPx()
        // above this foot, the part before has drawn its ring straight: the box's colour goes back over it
        val over = reach - size.height
        if (over > 0) for (x in floatArrayOf(0f, size.width - side)) drawRect(tone.box, Offset(x, -over), Size(side, over))
        // the page ground outside the round corners
        clipRect(top = size.height - reach, bottom = size.height) {
            drawPath(Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(0f, size.height - reach, size.width, size.height))
                addRoundRect(RoundRect(0f, size.height - reach * 2, size.width, size.height, bottomLeftCornerRadius = r, bottomRightCornerRadius = r))
            }, T.ground)
            ringStroke(tone.bright, size.height - reach * 2, size.height - RING.toPx() / 2)
        }
    })
}

private val RING = 2.dp

/** The ring between [from] and [to] (the middle of the line), its corners those of the box. */
private fun DrawScope.ringStroke(color: Color, from: Float, to: Float) {
    val w = RING.toPx()
    drawRoundRect(color, Offset(w / 2, from), Size(size.width - w, to - from), CornerRadius(BOX_CORNER.toPx() - w / 2), style = Stroke(w))
}

/** The round top of a ring that begins at [at]: the page ground outside its corners, and the ring over them. */
private fun DrawScope.roundTop(color: Color, at: Float) {
    val r = CornerRadius(BOX_CORNER.toPx())
    val reach = BOX_CORNER.roundToPx().toFloat()
    // only as deep as the corners are: the round shape goes on below, where nothing is painted
    clipRect(top = at, bottom = at + reach) {
        drawPath(Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(0f, at, size.width, at + reach))
            addRoundRect(RoundRect(0f, at, size.width, at + reach * 2, topLeftCornerRadius = r, topRightCornerRadius = r))
        }, T.ground)
    }
    ringStroke(color, at + RING.toPx() / 2, maxOf(size.height, at + reach) + reach * 2)
}

/**
 * The ring round one card, 2 dp in its day's bright colour: the card is drawn in parts, each its share of it ([RingTop] begins
 * it, [RingFoot] ends it; [opens]: the part right under the top). Over whatever the part holds, a swiped or flashing row too.
 */
private fun Modifier.boxRing(color: Color, opens: Boolean): Modifier = drawWithContent {
    drawContent()
    val r = BOX_CORNER.toPx()
    clipRect { if (opens) roundTop(color, -BOX_INSET.roundToPx().toFloat()) else ringStroke(color, -r * 2, size.height + r * 2) }
}


/**
 * The date under a pill's time: "25 Dec".
 */
@Composable
private fun pillDate(at: Long): String = remember(at) { SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(at)) }

/**
 * A session's time ("10:00") in a pill of its day's colour; TalkBack hears the date with it. [date] ("25 Dec") goes under the
 * time, inside the room the header already has, so a header never grows as it sticks.
 */
@Composable
private fun TimePill(at: Long, hue: DayHue, date: String? = null) {
    val tone = DayTones.of(hue)
    val said = sessionDateWords(at)
    Box(Modifier.widthIn(min = 56.dp).heightIn(min = 36.dp).clip(RoundedCornerShape(14.dp)).background(tone.pill).semantics { contentDescription = said }
        .padding(horizontal = 9.dp, vertical = if (date == null) 8.dp else 3.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.clearAndSetSemantics { }, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(remember(at) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(at)) },
                style = Type.bodyLarge.copy(fontWeight = FontWeight.Bold, color = tone.ink, fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false)
            if (date != null) Text(date, style = Type.tiny.copy(color = tone.ink, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
        }
    }
}

/**
 * A session card's header: its time in a pill, "1:42:10 · 4 clips · 2 videos" as its heading, an exception line only when there
 * is one (Recording now in red, Saving 40%, a failed save, Sound kept until …), and when open the OBS file's name, quietly;
 * ⋮ and the chevron. [showDate]: it sticks at the top with its date box's heading scrolled away, or it began on another day than its box, so it
 * shows the date too.
 * A tap on the words or the chevron opens or folds it in place. [title] names it to TalkBack ("Sunday, 10:00").
 */
@Composable
internal fun SessionHead(at: Long, hue: DayHue, showDate: Boolean, title: String, facts: String, exception: Pair<String, Color>?, file: String?, open: Boolean,
                         mark: String? = null, onToggle: () -> Unit, onMore: () -> Unit) {
    val big = bigText()
    val date = if (showDate) pillDate(at) else null
    // large text on a narrow phone: the time and the keys on a line of their own, so the words get the card's whole width
    val stacked = LocalDensity.current.fontScale > 1.1f && with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } < 390.dp
    val words: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = if (open) "Fold" else "Open", onClick = onToggle)
            .semantics(mergeDescendants = true) { heading(); stateDescription = if (open) "Open" else "Folded" }.padding(vertical = 2.dp),
            // one line sits level with the time pill
            verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically)) {
            Text(facts, style = Type.bodyLarge.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                maxLines = if (big) 3 else 2, overflow = TextOverflow.Ellipsis)
            if (exception != null) Text(exception.first, style = Type.body.copy(color = exception.second), maxLines = if (big) 3 else 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (mark != null) Text(mark, style = Type.body.copy(color = T.warning), maxLines = if (big) 3 else 2, overflow = TextOverflow.Ellipsis)
            if (open && file != null) Text(file, style = Type.small.copy(color = T.muted), maxLines = if (big) 3 else 1, overflow = TextOverflow.Ellipsis)
        }
    }
    // ⋮ and the chevron keep to the top, so they stay under the finger when the file name comes and goes with open and fold
    val keys: @Composable RowScope.() -> Unit = {
        Box(Modifier.align(Alignment.Top).size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onMore).semantics { contentDescription = "More about $title" },
            contentAlignment = Alignment.Center) { Icon(Icons.Outlined.MoreVert, null, tint = T.text2) }
        Box(Modifier.align(Alignment.Top).size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = if (open) "Fold" else "Open", onClick = onToggle)
            .semantics { contentDescription = (if (open) "Fold " else "Open ") + title }, contentAlignment = Alignment.Center) {
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = T.text2)
        }
    }
    val card = Modifier.fillMaxWidth().clip(cardTop()).background(T.surface)
        .heightIn(min = 72.dp).padding(start = CARD_INSET, top = 10.dp, bottom = 8.dp)
    if (stacked) Column(card) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TimePill(at, hue)
            // beside the pill here: the keys' 48 dp hold it
            Text(date.orEmpty(), style = Type.body.copy(color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 8.dp))
            keys()
        }
        words(Modifier.fillMaxWidth().padding(end = CARD_INSET))
    } else Row(card, verticalAlignment = Alignment.CenterVertically) {
        TimePill(at, hue, date)
        Spacer(Modifier.width(10.dp))
        words(Modifier.weight(1f))
        keys()
    }
}

/**
 * The header of a card that isn't an open-and-fold session: clips no OBS recording holds ("No recording"), or a search's card
 * ([at] its session's start, with its time pill; its facts are then the [title], with no line under it). [onOpen], when there is
 * one, opens the session.
 */
@Composable
internal fun CardHead(at: Long?, hue: DayHue, title: String, facts: String?, showDate: Boolean, onOpen: (() -> Unit)?) {
    val big = bigText()
    Row(Modifier.fillMaxWidth().clip(cardTop()).background(T.surface).heightIn(min = 64.dp)
        .then(if (onOpen != null) Modifier.clickable(role = Role.Button, onClickLabel = "Open the session", onClick = onOpen) else Modifier)
        .semantics(mergeDescendants = true) { heading() }.padding(start = CARD_INSET, end = 16.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (at != null) TimePill(at, hue, if (showDate) pillDate(at) else null)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = Type.bodyLarge.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"), maxLines = if (big) 3 else 2, overflow = TextOverflow.Ellipsis)
            if (facts != null) Text(facts, style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"), maxLines = if (big) 3 else 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** How far a card's sound, hairlines and pictures keep from its edges, the same on both sides. */
internal val CARD_INSET = 10.dp

/**
 * A part of a card between its header and foot, on the card's surface, [sides] in from its edges. [ends]: the card's last part,
 * with its bottom corners.
 */
@Composable
internal fun CardPart(sides: Dp = CARD_INSET, ends: Boolean = false, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().cardEnd(ends).background(T.surface).padding(horizontal = sides)) { content() }
}

/** A folded session's real sound, 36 dp, its clips lit; a tap opens the session. A plain quiet line when its sound isn't known. */
@Composable
internal fun FoldedStrip(peaks: FloatArray?, lit: List<ClosedFloatingPointRange<Float>>, title: String, lengthMs: Long = 0,
                        obs: List<Pair<Long, Long>> = emptyList(), words: String? = null, onOpen: () -> Unit) {
    // 48 dp to touch, the sound drawn 36 dp high in it
    Box(Modifier.fillMaxWidth().padding(bottom = 6.dp).heightIn(min = 48.dp).then(if (words == null) Modifier.height(48.dp) else Modifier).clickable(role = Role.Button, onClickLabel = "Open", onClick = onOpen)
        .semantics { contentDescription = "The sound of $title" + (words?.let { ". $it" } ?: "") + (swappedWords(obs)?.let { ". $it" } ?: "") }.padding(vertical = 6.dp)
        .clip(RoundedCornerShape(10.dp)).background(SoundGround).obsMarks(shares(obs, lengthMs))) {
        if (lit.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
            lit.forEach { r -> val x0 = r.start * size.width; drawRect(T.litStretch, Offset(x0, 0f), Size(maxOf(4.dp.toPx(), r.endInclusive * size.width - x0), size.height)) }
        }
        if (words != null) WaveWords(words, Modifier.fillMaxWidth().align(Alignment.Center).padding(horizontal = 4.dp))
        else SoundBars(peaks, Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 6.dp), lit = lit)
    }
}

/**
 * An open session's sound: round Play (or, while the sound isn't on this phone, its save state in Play's place), then the sound
 * 48 dp high with the clips' numbers above it. A tap or a drag plays from there (a drag seeks once, at release); a number scrolls to
 * its clip. The time shows while it plays; without the sound a tap says why.
 */
@Composable
internal fun OpenSound(peaks: FloatArray?, lengthMs: Long, spans: List<Pair<Long, Long>>, numbers: List<Int>, headMs: Long?, playing: Boolean,
                       sound: SessionSound, said: String?, onSeek: (Long) -> Unit, onNumber: (Int) -> Unit, onPlay: () -> Unit, tone: DayTone,
                       obs: List<Pair<Long, Long>> = emptyList(), words: String? = null) {
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.padding(bottom = 0.dp)) {
                when {
                    sound.here -> Box(Modifier.size(56.dp).clip(CircleShape).background(T.primary).clickable(role = Role.Button, onClick = onPlay)
                        .semantics { contentDescription = if (playing) "Stop" else "Play the whole recording" }, contentAlignment = Alignment.Center) {
                        Icon(if (playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, null, tint = T.onPrimary, modifier = Modifier.size(30.dp))
                    }
                    sound.button != null -> Box(Modifier.size(56.dp).clip(CircleShape).background(if (sound.enabled) T.secondaryContainer else T.raised)
                        .clickable(enabled = sound.enabled, role = Role.Button, onClick = sound.onButton).semantics { contentDescription = sound.button },
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.FileDownload, null, tint = if (sound.enabled) T.onSecondaryContainer else T.muted, modifier = Modifier.size(26.dp))
                    }
                    sound.progress != null -> Box(Modifier.size(56.dp).semantics { contentDescription = sound.line }, contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(progress = { sound.progress.coerceIn(0f, 1f) }, modifier = Modifier.size(44.dp), color = T.primary, trackColor = T.raised)
                    }
                    else -> Box(Modifier.size(56.dp).clip(CircleShape).background(T.raised).semantics { contentDescription = sound.line.ifBlank { "The sound isn't on this phone yet" } },
                        contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Headphones, null, tint = T.muted, modifier = Modifier.size(24.dp)) }
                }
            }
            Box(Modifier.weight(1f)) { SessionWave(peaks, lengthMs, spans, numbers, headMs, onSeek, onNumber, height = 56.dp, tone = tone, obs = obs, words = words) }
        }
        if (obs.isNotEmpty()) ObsLegend(Modifier.padding(start = 66.dp, top = 4.dp))
        val line = when {
            said != null -> said to T.warning
            headMs != null -> clipLength(headMs) + " of " + clipLength(lengthMs) to T.text2
            !sound.here && sound.line.isNotBlank() -> sound.line to T.text2
            else -> null
        }
        if (line != null) Text(line.first, style = Type.body.copy(color = line.second, fontFeatureSettings = "tnum"),
            modifier = Modifier.padding(start = 66.dp, top = 2.dp).semantics { liveRegion = LiveRegionMode.Polite })
    }
}

/**
 * The session's sound across its whole length: every clip's stretch lit, its number over it (numbers closer than 22 dp share a
 * pill, "3–4"). A tap seeks there; a drag shows where it will go and seeks once, at release. A number scrolls to its clip.
 * A quiet flat line when the sound isn't known, never made-up bars.
 */
@Composable
internal fun SessionWave(peaks: FloatArray?, lengthMs: Long, spans: List<Pair<Long, Long>>, numbers: List<Int>, headMs: Long?,
                         onSeek: (Long) -> Unit, onNumber: (Int) -> Unit, height: Dp = 48.dp, tone: DayTone, obs: List<Pair<Long, Long>> = emptyList(),
                         words: String? = null) {
    val seek by rememberUpdatedState(onSeek)
    val len by rememberUpdatedState(lengthMs.coerceAtLeast(1))
    var scrub by remember { mutableStateOf<Float?>(null) } // a share of the width, while dragging
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val w = maxWidth
        val wPx = with(density) { w.toPx() }.coerceAtLeast(1f)
        Column {
            if (numbers.isNotEmpty()) {
                val pills = mergeNumbers(numbers.indices.map { i -> numbers[i] to wPx * ((spans[i].first + spans[i].second) / 2f / len) }, with(density) { 22.dp.toPx() })
                val marks = numbers.indices.map { i -> numbers[i] to wPx * ((spans[i].first + spans[i].second) / 2f / len) }
                val touch = mergeNumbers(marks, with(density) { 48.dp.toPx() })
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    pills.forEach { pl ->
                        // wider with large text, so a number is never cut
                        val pw: Dp = (if (pl.label.length > 2) (14 + 8 * pl.label.length).dp else 32.dp) * LocalDensity.current.fontScale.coerceAtLeast(1f)
                        val x = with(density) { pl.x.toDp() } - pw / 2
                        Box(Modifier.align(Alignment.CenterStart).offset(x = x.coerceIn(0.dp, (w - pw).coerceAtLeast(0.dp))).width(pw).clearAndSetSemantics { },
                            contentAlignment = Alignment.Center) {
                            // the clip numbers in the session's day colour
                            Text(pl.label, style = Type.small.copy(fontWeight = FontWeight.Bold, color = tone.onBright, fontFeatureSettings = "tnum"), maxLines = 1,
                                modifier = Modifier.heightIn(min = 22.dp).widthIn(min = 22.dp).clip(RoundedCornerShape(11.dp)).background(tone.bright)
                                    .padding(horizontal = 6.dp, vertical = 2.dp), textAlign = TextAlign.Center)
                        }
                    }
                    touch.forEach { t ->
                        val a = with(density) { marks[t.clips.first()].second.toDp() }; val b = with(density) { marks[t.clips.last()].second.toDp() }
                        val tw = maxOf(48.dp, b - a + 32.dp)
                        Box(Modifier.offset(x = ((a + b) / 2 - tw / 2).coerceIn(0.dp, (w - tw).coerceAtLeast(0.dp))).width(tw).height(48.dp)
                            .clickable(role = Role.Button, onClickLabel = "Show") { onNumber(t.clips.first()) }
                            .semantics { contentDescription = "Clip " + t.label })
                    }
                }
            }
            val lit = spans.map { (a, b) -> (a.toFloat() / len)..(b.toFloat() / len) }
            Box((if (words == null) Modifier.height(height) else Modifier.heightIn(min = height)).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(SoundGround).testTag("sessionWave")
                .semantics {
                    contentDescription = "The session's sound" + (words?.let { ". $it" } ?: "") + (swappedWords(obs)?.let { ". $it" } ?: "")
                    stateDescription = headMs?.let { clipLength(it) + " of " + clipLength(len) } ?: clipLength(len)
                    progressBarRangeInfo = ProgressBarRangeInfo((headMs ?: 0L).toFloat() / len, 0f..1f)
                    setProgress { v -> seek((v.coerceIn(0f, 1f) * len).toLong()); true }
                }
                .pointerInput(Unit) { detectTapGestures { o -> seek((o.x / size.width).coerceIn(0f, 1f).let { (it * len).toLong() }) } }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { o -> scrub = (o.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = { scrub?.let { seek((it * len).toLong()) }; scrub = null },
                        onDragCancel = { scrub = null },
                    ) { ch, _ -> scrub = (ch.position.x / size.width).coerceIn(0f, 1f) } // where the finger is
                }.obsMarks(shares(obs, len))) {
                val hl = T.primary.copy(alpha = 0.18f)
                Canvas(Modifier.fillMaxSize()) {
                    lit.forEach { r ->
                        val x0 = r.start * size.width; val x1 = maxOf(x0 + 6.dp.toPx(), r.endInclusive * size.width)
                        drawRoundRect(hl, Offset(x0, 0f), Size(x1 - x0, size.height), CornerRadius(6.dp.toPx()))
                    }
                }
                if (words != null) WaveWords(words, Modifier.fillMaxWidth().align(Alignment.Center).padding(horizontal = 4.dp, vertical = 4.dp))
                else SoundBars(peaks, Modifier.fillMaxSize().padding(horizontal = 2.dp, vertical = 6.dp), lit = lit)
                val line = scrub ?: headMs?.let { it.toFloat() / len }
                if (line != null) Canvas(Modifier.fillMaxSize()) {
                    val x = line.coerceIn(0f, 1f) * size.width
                    drawRoundRect(Color.White, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height), CornerRadius(1.dp.toPx()))
                }
                scrub?.let { s ->
                    Text(clipLength((s * len).toLong()), style = Type.small.copy(color = T.onPrimary, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                        modifier = Modifier.offset(x = (w * s - 24.dp).coerceIn(0.dp, (w - 56.dp).coerceAtLeast(0.dp))).clip(RoundedCornerShape(8.dp))
                            .background(T.primary).padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
        }
    }
}

/** A clip's video facts, as its row, its ⋮ and Clip info all see them: the card (null: none) and the video on this phone. */
@Composable
internal fun rememberRowCard(x: ListClip): Pair<VideoCard?, PhoneVideo?> {
    val phone by PhoneVideos.videos.collectAsState()
    if (x.file == null || x.inFile == null) return null to null
    val available by Booth.available.collectAsState()
    val jobs by Booth.jobs.collectAsState()
    // the recording whose video stands for it (the one it belongs to, unless only the other has one), and its part there
    val file = videoFile(x.r, x.c, phone.keys, jobs) ?: x.file
    val inFile = if (file == x.file) x.inFile else remember(x.r, x.c, file) { x.r.partIn(file, x.c) } ?: x.inFile
    val lists by Booth.lists.collectAsState()
    val coming by PhoneVideos.coming.collectAsState()
    val wanted by PhoneVideos.wanted.collectAsState()
    val controller by Director.canSendClipList.collectAsState()
    val key = "$file|${x.c.id}"
    // (an update is asked of the clip's own recording, while the video it replaces may be of another)
    val video = phone[key] ?: videoFile(x.r, x.c, phone.keys)?.let { phone["$it|${x.c.id}"] }
    val job = remember(jobs, file) { Booth.latestVideos(file, jobs) }[x.c.id]
    val sig = lists[file]?.firstOrNull { it.id == x.c.id }?.sig
    val videoClip = video?.let { x.r.partIn(it.obsFile, x.c) } ?: inFile
    val change by produceState<VideoEdit.Change?>(null, video, videoClip) {
        value = if (video == null) null else withContext(Dispatchers.IO) { runCatching { VideoEdit.change(video, videoClip, x.r, x.c) }.getOrNull() }
    }
    val ch = change?.takeIf { !it.none && video != null && video.keptAs != VideoEdit.sigOf(videoClip) }
    val link by Director.link.collectAsState()
    val outdated = job?.done == true && dev.sharptalons.obsdirector.core.VideoQueue.changed(job, sig)
    val requests by Booth.requests.collectAsState()
    val room by PhoneVideos.noRoom.collectAsState()
    val wish = wanted[key] ?: video?.let { v -> wanted.values.firstOrNull { it.replaces == v.key } }
    return videoCard(videoFacts(available, controller, video, coming[key], ch, job, outdated, wish, rememberQueuePlace(job), inFile.startMs,
        PhoneVideos.mineCut(wish?.obsFile ?: file, x.c.id) ?: VideoQueue.cut(inFile), sameFailureAgain(job, lists[file]?.firstOrNull { it.id == x.c.id }?.takeIf { !controller }?.asClip() ?: inFile), !controller && requests.any { it.file == file && it.clip.id == x.c.id }, room[key] ?: 0, notRecorded = notRecordedNow(x.r, x.c), unrecorded = unrecordedNow(video?.obsFile ?: file, x.c.id, job, video), listener = link == LinkState.CONNECTED && !controller, away = link != LinkState.CONNECTED).copy(elsewhere = elsewhere(x.r, x.c, file))) to video
}

/**
 * A numbered clip row: its picture (104×66, the video's frame or its real sound, with its number and length; a tap plays or stops
 * it), its name (the words searched for lit), start time and who made it, ONE status line, at most one button (Download, Update or
 * Try again), and ⋮. A tap on the rest of the row opens its Clip info; holding it starts choosing clips. While choosing, a tap
 * chooses it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ClipLine(x: ListClip, card: VideoCard?, video: PhoneVideo?, playing: Boolean, loading: Boolean, flashing: Boolean, query: String,
                      tags: Boolean, selecting: Boolean, selected: Boolean, tone: DayTone, last: Boolean,
                      onThumb: () -> Unit, onOpen: () -> Unit, onSelect: () -> Unit, onButton: () -> Unit, onMore: () -> Unit) {
    val big = bigText()
    val bg by animateColorAsState(when { flashing -> T.primary.copy(alpha = 0.26f); selected -> T.secondaryContainer.copy(alpha = 0.55f); else -> T.surface }, label = "flash")
    // outlined too while lit, so it isn't told by colour alone
    val ring by animateColorAsState(if (flashing) T.primary else Color.Transparent, label = "ring")
    val hairline = if (last) Color.Transparent else T.border
    val title = x.c.label.ifBlank { clipTitle(x.r, x.c) }
    // never "Not in an OBS recording": a loose clip's card says it, and a kept session's header says where its clips are
    val status = rowStatus(card, choppy = remember(x.c, x.r.sessionGaps, x.r.gaps) {
        soundLabel(x.r, x.c) != "OBS sound" && ClipRepair.choppy(x.c, x.r) })
    val button = if (selecting) null else card?.takeIf { it.act == VideoAct.DOWNLOAD || it.act == VideoAct.UPDATE || it.act == VideoAct.TRY_ROOM || it.step == VideoStep.FAILED && it.act != null }
    val time = x.clock + " · " + x.by
    Column(Modifier.fillMaxWidth().testTag(if (flashing) "flashing" else "row-${x.c.id}").background(bg).border(2.dp, ring, RoundedCornerShape(12.dp))
        .drawBehind {
            val inset = CARD_INSET.toPx()
            drawLine(hairline, Offset(inset, size.height - 0.5f), Offset(size.width - inset, size.height - 0.5f), strokeWidth = 1.dp.toPx())
        }
        .combinedClickable(role = Role.Button, onClickLabel = if (selecting) (if (selected) "Unselect" else "Select") else "Open Clip info",
            onLongClickLabel = if (selecting) null else "Select clips", onLongClick = if (selecting) null else onSelect,
            onClick = if (selecting) onSelect else onOpen)
        .semantics { if (selecting) stateDescription = if (selected) "Selected" else "Not selected" }
        .padding(start = CARD_INSET, end = if (selecting || big) CARD_INSET else 0.dp, top = 10.dp, bottom = if (last) 12.dp else 10.dp)) {
        val check: @Composable () -> Unit = {
            if (selecting) Icon(if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, null,
                tint = if (selected) T.primary else T.text2, modifier = Modifier.size(26.dp))
        }
        val more: @Composable () -> Unit = {
            if (!selecting) Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onMore).semantics { contentDescription = "More for ${x.c.shortName()}" },
                contentAlignment = Alignment.Center) { Icon(Icons.Outlined.MoreVert, null, tint = T.text2) }
        }
        val words: @Composable (Modifier) -> Unit = { m ->
            Column(m, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // the name takes the free width up to ⋮ (two lines when long), the star straight after it
                    Text(lit(title, query), style = Type.bodyLarge.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium), maxLines = if (big) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (x.c.favourite) Icon(Icons.Outlined.Star, "Starred", tint = Tints.amber.ink, modifier = Modifier.size(18.dp))
                }
                Text(time, style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"), maxLines = if (big) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                // the status line is never cut: it may take a second line on a narrow screen
                // on the PC's queue: a pill with its place, or how far it is being made
                if (card?.step == VideoStep.WAITING || card?.step == VideoStep.EXTRACTING) QueuePill(card.short,
                    if (card.step == VideoStep.EXTRACTING) card.extracted else null,
                    Modifier.padding(top = 4.dp).testTag("status").semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, later = card.note)
                else if (status != null) Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.testTag("status").semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                    val ink = if (status.second == VideoTone.PLAIN) T.text2 else toneInk(status.second)
                    Icon(card?.let { stepIcon(it.step) } ?: Icons.Outlined.WarningAmber, null, tint = ink, modifier = Modifier.padding(top = 1.dp).size(18.dp))
                    Text(status.first, style = Type.body.copy(fontWeight = FontWeight.Medium, color = ink))
                }
                card?.missing?.let { Text(it, style = Type.body.copy(fontWeight = FontWeight.Medium, color = T.warning)) }
                if (tags && x.c.tags.isNotEmpty()) Row(Modifier.padding(top = 3.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    x.c.tags.take(3).forEach { SmallLabel(tagLabel(it)) }
                }
                // Update and Try again under the words, so the name keeps its width; Download is a round key at the end
                if (button != null && (big || button.act != VideoAct.DOWNLOAD)) Box(Modifier.padding(top = 6.dp)) { RowAction(button, onButton) }
            }
        }
        if (big) {
            // large text: the picture and ⋮ on a line of their own, the words under them across the whole width
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                check(); ClipThumb(x, video, playing, loading, tone, if (selecting) onSelect else onThumb); Box(Modifier.weight(1f)); more()
            }
            words(Modifier.fillMaxWidth().padding(top = 8.dp))
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            check()
            ClipThumb(x, video, playing, loading, tone, if (selecting) onSelect else onThumb)
            // the words run up to the keys (⋮ has its own room round its dots), so a time and a name fit at 360 dp
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                words(Modifier.weight(1f))
                if (button != null && button.act == VideoAct.DOWNLOAD) RowAction(button, onButton)
                more()
            }
        }
    }
}

/** [text] with every place it holds [query] lit in the primary colour. */
@Composable
private fun lit(text: String, query: String): AnnotatedString {
    val ranges = litRanges(text, query)
    if (ranges.isEmpty()) return AnnotatedString(text)
    val on = SpanStyle(color = T.primary, fontWeight = FontWeight.SemiBold)
    return buildAnnotatedString { append(text); ranges.forEach { addStyle(on, it.first, it.last + 1) } }
}

/** The row's one button: Download (round), Update (amber) or Try again. */
@Composable
private fun RowAction(card: VideoCard, onClick: () -> Unit) {
    if (card.act == VideoAct.DOWNLOAD) Box(Modifier.size(48.dp).clip(CircleShape).background(T.primary).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = card.buttonName ?: "Download" }, contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.FileDownload, null, tint = T.onPrimary, modifier = Modifier.size(24.dp))
    } else if (card.step == VideoStep.FAILED) PagePill("Try again", card.buttonName ?: "Try again", VideoTone.RED, onClick = onClick)
    else PagePill(card.button ?: "Update", card.buttonName ?: "Update the video", card.tone, onClick = onClick)
}

internal fun stepIcon(s: VideoStep): ImageVector = when (s) {
    VideoStep.DOWNLOADING -> Icons.Outlined.FileDownload
    VideoStep.CHANGED -> Icons.Outlined.WarningAmber
    VideoStep.FAILED -> Icons.Outlined.ErrorOutline
    VideoStep.EXTRACTING, VideoStep.READY, VideoStep.UPDATING -> Icons.Outlined.Laptop
    VideoStep.WAITING -> Icons.Outlined.HourglassTop
    VideoStep.COMING -> Icons.Outlined.Schedule
    VideoStep.ON_PHONE -> Icons.Outlined.Check
    VideoStep.NONE -> Icons.Outlined.Headphones
}

/** A clip row's picture, 104×66: the video's frame or the clip's real sound, its number top left, its length bottom right. */
@Composable
private fun ClipThumb(x: ListClip, video: PhoneVideo?, playing: Boolean, loading: Boolean, tone: DayTone, onClick: () -> Unit) {
    val label = x.c.shortName()
    // (a clip still being recorded has its bars from the loudness alone)
    val words = if (video != null || x.r.live) null else waveWords(Outlines.clipKey(x.c.id), rememberClipPeaks(x.r, x.c))
    // 104×66, taller only when large text needs the room for its number and length
    Box(Modifier.width(if (words != null && bigText()) 180.dp else 104.dp).heightIn(min = 66.dp).clip(RoundedCornerShape(14.dp)).background(if (video != null) Color.Black else SoundGround)
        .clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = (if (playing) "Stop " else if (video != null) "Play the video of " else "Play ") + label + (words?.let { ". $it" } ?: "") },
        contentAlignment = Alignment.Center) {
        if (video != null) {
            val frame = rememberFrame(video.path, video.savedAt)
            // the frame fills the box, cropped from the middle; it never sets the box's height (a tall phone video would stretch the row)
            if (frame != null) Image(frame, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        } else {
            val peaks = rememberClipPeaks(x.r, x.c)
            // (room above and below for the number and the length)
            val grown = LocalDensity.current.fontScale.coerceAtLeast(1f)
            if (words != null) WaveWords(words, Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 25.dp * grown, bottom = 22.dp * grown))
            else SoundBars(peaks, Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 10.dp))
        }
        when {
            loading -> CircularProgressIndicator(Modifier.size(24.dp), color = T.primary, strokeWidth = 2.5.dp)
            playing -> Box(Modifier.size(32.dp).clip(CircleShape).background(T.playOverPicture), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Stop, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
        if (x.n > 0) Text("${x.n}", style = Type.tiny.copy(fontWeight = FontWeight.Bold, color = tone.onBright, fontFeatureSettings = "tnum"), textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.TopStart).padding(6.dp).widthIn(min = 20.dp).clip(CircleShape).background(tone.bright).padding(horizontal = 4.dp, vertical = 1.dp))
        Text(clipLength(if (video != null && video.lengthMs > 0) video.lengthMs else x.c.keptMs),
            style = Type.small.copy(fontWeight = FontWeight.SemiBold, color = Color.White, fontFeatureSettings = "tnum"),
            modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp).clip(RoundedCornerShape(6.dp)).background(T.lengthOverPicture).padding(horizontal = 5.dp))
    }
}

/**
 * An open session without clips: "No clips yet" and what to do. A kept session (only its sound) also offers Make a clip from the
 * sound, which starts at the playhead once its sound was played or moved (else at the start, as before), and how long it is kept.
 */
@Composable
internal fun NoClips(kept: Boolean, hasSound: Boolean, keptLine: String?, onMake: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("No clips yet", style = Type.lead.copy(fontSize = 18.sp, fontWeight = FontWeight.Medium), textAlign = TextAlign.Center)
        Text(when {
            !kept -> "Tap Start clip on Monitor while it records, or make one in the editor."
            hasSound -> "Play the sound and stop at the moment you want, then make a clip from there."
            else -> "No sound was saved for this session."
        }, style = Type.body.copy(fontSize = 15.sp, color = T.text2), textAlign = TextAlign.Center)
        if (kept && hasSound) Box(Modifier.padding(top = 4.dp)) { PagePill("Make a clip from the sound", bright = true, icon = Icons.Outlined.ContentCut, onClick = onMake) }
        if (keptLine != null) Text(keptLine, style = Type.body.copy(color = T.warning), textAlign = TextAlign.Center)
    }
}

/** Makes a clip from kept session [r]'s sound at [atMs] (the start of its sound when null), a minute long, and opens Edit audio on it. */
internal fun makeClipFromSound(r: Recording, lengthMs: Long, atMs: Long?) {
    // [atMs] and [lengthMs] are the card's, counted from where its kept sound begins
    val first = r.segments.minOfOrNull { it.startMs } ?: 0L
    val end = r.shownFromMs + lengthMs
    val from = (atMs?.let { r.shownFromMs + it } ?: first).coerceIn(0L, maxOf(0L, end - 1000))
    // named as the session's clips are, numbered after the last of them (as Director numbers clips by name)
    val name = r.clips.firstNotNullOfOrNull { it.name.ifBlank { null } } ?: recordingTitle(r)
    val number = maxOf(nextClipNumber(ClipStore.recordings.value, name), (r.clips.maxOfOrNull { it.number } ?: 0) + 1)
    val c = Clip(id = ClipStore.newId(), startMs = from, endMs = minOf(from + 60_000, maxOf(from + 1000, end)), name = name, number = number)
    ClipStore.addClip(r.file, c)
    ClipEditing.open(r.copy(clips = r.clips + c), c)
}

/** A clip's or a session's ⋮ sheet: its name and a line, then one row per action ([content] gets a "close the sheet" to call before acting). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MenuSheet(title: String, sub: String, onDismiss: () -> Unit, content: @Composable (done: () -> Unit) -> Unit) {
    val body: @Composable () -> Unit = {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
            Column(Modifier.padding(bottom = 8.dp).semantics(mergeDescendants = true) { heading() }) {
                Text(title, style = Type.lead.copy(fontSize = 20.sp, fontWeight = FontWeight.Medium))
                Text(sub, style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"))
            }
            content(onDismiss)
        }
    }
    if (PickSheetInline.on) Box(Modifier.fillMaxSize().background(T.scrim).clickable(onClick = onDismiss).testTag("menuSheet"), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(T.surface).clickable(enabled = false) {}
            .verticalScroll(rememberScrollState()).padding(top = 12.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp).size(32.dp, 4.dp).clip(CircleShape).background(T.outline))
            body()
        }
    } else ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) { body() }
}

@Composable
internal fun MenuRow(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val ink = if (danger) T.negative else T.text
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(24.dp))
        Text(label, style = Type.bodyLarge.copy(fontSize = 17.sp, color = ink))
    }
}

/** The kept session's ⋮: Make a clip from the sound, how long it is kept, and Delete this session. */
@Composable
internal fun KeptMenu(r: Recording, sub: String, hasSound: Boolean, onMake: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    // the session going on now is still being saved: it can't be deleted
    MenuSheet(recordingTitle(r), sub, onDismiss) { done ->
        if (hasSound) MenuRow(Icons.Outlined.ContentCut, "Make a clip from the sound") { done(); onMake() }
        if (!r.live) MenuRow(Icons.Outlined.Delete, "Delete this session", danger = true) { done(); onDelete() }
    }
}
