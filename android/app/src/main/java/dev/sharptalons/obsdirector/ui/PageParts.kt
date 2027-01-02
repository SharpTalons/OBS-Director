package dev.sharptalons.obsdirector.ui

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.runtime.getValue
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.audio.PeaksCache
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import dev.sharptalons.obsdirector.core.Outline
import dev.sharptalons.obsdirector.core.Outlines
import dev.sharptalons.obsdirector.core.Wave
import dev.sharptalons.obsdirector.core.VideoQueue
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Booth
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.RepairManager
import dev.sharptalons.obsdirector.core.VideoEdit
import dev.sharptalons.obsdirector.core.VideoJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * Pieces the clip info page and the session pages share (pictures 7 and 8 of the 0.30 review): the dark page's top
 * line, the same bottom tool bar as the editors, the clip's real sound as a picture, and the video card.
 */

/** Large text (the phone's font size well above normal): lines may wrap instead of ending in "…". */
@Composable
internal fun bigText(): Boolean = LocalDensity.current.fontScale >= 1.3f

/** The deep blue the sound is drawn on (the session card, a clip's picture without video). */
internal val SoundGround = Level.session.bg

/** A page's top: Back, [title] (one line; more with large text) over an optional [sub], then [end] (star, ⋮). At least 64 dp. */
@Composable
internal fun PageHead(title: String, sub: String?, onBack: () -> Unit, end: @Composable () -> Unit = {}) {
    val big = bigText()
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onBack).semantics { contentDescription = "Back" },
            contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, tint = T.text) }
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
            Text(title, style = if (sub == null) Type.bodyLarge.copy(color = T.text2) else Type.body.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
                maxLines = if (big) 3 else 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, style = Type.meta.copy(color = T.text2), maxLines = if (big) 3 else 1, overflow = TextOverflow.Ellipsis)
        }
        end()
    }
}

/** The star of a clip, a 48 dp toggle. */
@Composable
internal fun StarToggle(on: Boolean, onChange: (Boolean) -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).toggleable(value = on, role = Role.Checkbox, onValueChange = onChange)
        .semantics { contentDescription = "Star" }, contentAlignment = Alignment.Center) {
        Icon(if (on) Icons.Outlined.Star else Icons.Outlined.StarBorder, null, tint = if (on) Tints.amber.ink else T.text2, modifier = Modifier.size(26.dp))
    }
}

/** A full row of the clip page's tools: icon, title and line, one key; with large text the key goes under the words. */
@Composable
internal fun ToolLine(icon: @Composable () -> Unit, title: String, line: String, modifier: Modifier = Modifier, titleColor: Color = T.text,
                      live: Boolean = false, key: (@Composable () -> Unit)? = null) {
    val big = bigText()
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) { icon() }
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { if (live) liveRegion = LiveRegionMode.Polite }) {
                Text(title, style = Type.bodyLarge.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = titleColor))
                Text(line, style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"))
            }
            if (key != null && !big) key()
        }
        if (key != null && big) Box(Modifier.align(Alignment.End)) { key() }
    }
}

/**
 * The floating bar at the foot of a clip's page and of both players, in the editors' tool style: Rename, Edit audio,
 * Clip Studio, Share. The keys spread over the width.
 */
@Composable
internal fun ClipToolBar(sharing: Boolean, onNote: () -> Unit, onAudio: () -> Unit, onStudio: () -> Unit, onShare: () -> Unit, modifier: Modifier = Modifier,
                         unfinished: Boolean = false) {
    val shape = RoundedCornerShape(28.dp)
    BoxWithConstraints(modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 10.dp)
        .shadow(8.dp, shape).clip(shape).background(T.actionBar)) {
        // with large text the four share the width and their names wrap, so none is cut off; else the editors' keys
        val big = bigText()
        Row((if (big) Modifier.width(maxWidth) else Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth)).heightIn(min = 64.dp).padding(horizontal = 4.dp, vertical = 4.dp)
            // as tall as the tallest key, no more: the keys fill the row's height
            .height(androidx.compose.foundation.layout.IntrinsicSize.Max),
            // by their tops, so the icons stay on one line when one label takes two
            verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.SpaceEvenly) {
            val keys = listOf(Triple("Rename", Icons.Outlined.Edit, onNote), Triple("Edit audio", Icons.Outlined.ContentCut, onAudio),
                Triple("Clip Studio", Icons.Outlined.Movie, onStudio), Triple(if (sharing) "Preparing…" else "Share", Icons.Outlined.Share, onShare))
            keys.forEach { (label, icon, act) ->
                // with large text the key grows to hold its whole label; else the editors' 56 dp key
                Box(if (big) Modifier.weight(1f) else Modifier, contentAlignment = Alignment.TopCenter) {
                    if (big) BigKey(label, icon, enabled = !(sharing && act === onShare), onClick = act)
                    else Row { ToolKey(label, icon, enabled = !(sharing && act === onShare), onClick = act) }
                    // Clip Studio holds changes not yet saved or exported: a dot by its icon, said aloud in words
                    if (unfinished && act === onStudio) Box(Modifier.align(Alignment.TopCenter).padding(start = 26.dp, top = 6.dp).size(8.dp)
                        .clip(CircleShape).background(Tints.amber.ink).semantics { contentDescription = "Clip Studio: carry on where you left off" })
                }
            }
        }
    }
}

/** A bar key for large text: the icon over its whole label (up to three lines), as tall as they need. */
@Composable
private fun BigKey(label: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp))
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { }.padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = if (enabled) T.text else T.muted, modifier = Modifier.size(24.dp))
        Text(label, style = Type.label.copy(color = if (enabled) T.text else T.muted), textAlign = TextAlign.Center, maxLines = 3)
    }
}

/** The kept outline of [key], in the same frame; a missing one is asked for, to be made first. */
@Composable
internal fun rememberOutline(key: String?): Outline? {
    val version by Outlines.version.collectAsState()
    val kept = remember(key, version) { key?.let { Outlines[it] } }
    if (kept == null && key != null) LaunchedEffect(key) { Outlines.want(key) }
    return kept
}

/** The words that stand in place of the waveform of [key] (null: draw it). [known]: what would be drawn has sound in it. */
@Composable
internal fun waveWords(key: String, known: FloatArray?): String? {
    val version by Outlines.version.collectAsState()
    return remember(key, version, known) {
        val state = Outlines.state(key)
        // (before the outline is made, the loudness kept while recording is a waveform already)
        if (state == Wave.MAKING && known?.any { it > 0f } == true) null else state.words
    }
}

/** [words] in the waveform's place: quiet, in the middle. */
@Composable
internal fun WaveWords(words: String, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(words, style = Type.small.copy(color = T.text2), textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clearAndSetSemantics { })
    }
}

/**
 * A clip's real sound, one value 0..1 per step, for its picture: the kept outline, in the first frame; before there is one,
 * the loudness the phone kept while recording, or the peaks read from its audio. Null when nothing is known (then a flat line
 * is drawn, never made-up bars).
 */
@Composable
internal fun rememberClipPeaks(r: Recording, c: Clip): FloatArray? {
    val context = LocalContext.current
    val kept = rememberOutline(Outlines.clipKey(c.id))
    val rough = remember(r.file, c.id, c.startMs, c.endMs, c.repairedFile, System.identityHashCode(r.envelope), kept) {
        PeaksCache.inMemory(r, c, c.startMs, c.endMs)?.takeIf { p -> p.any { it > 0f } }
            ?: if (kept != null) kept.peaks.takeIf { p -> p.any { it > 0f } } else clipRough(r, c.startMs, c.endMs)
    }
    if (kept != null) return rough
    val peaks by produceState<FloatArray?>(null, r.file, c.id, c.startMs, c.endMs, c.repairedFile) {
        value = null
        // the same read as the worker's, so it is done once, ahead of what isn't on screen; dropped when the row goes
        if (rough == null) value = try {
            PeaksCache.readClip(context, r, c, c.startMs, c.endMs).takeIf { p -> p.any { it > 0f } }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
    }
    return peaks ?: rough
}

/** [roughPeaks] of entry [r]'s own loudness, the running session's too. */
internal fun clipRough(r: Recording, fromMs: Long, toMs: Long): FloatArray? {
    val a = (fromMs / 100).toInt().coerceAtLeast(0); val b = ((toMs + 99) / 100).toInt().coerceAtLeast(a)
    val live = Director.liveEnvelopePart(r.file, a until b)
    return if (live != null) roughPeaks(live, 0, (b - a) * 100L) else roughPeaks(r.envelope, fromMs, toMs)
}

/**
 * Sound as bars ([barMeasure]), each as loud as the loudest moment it covers, scaled to the loudest of all; a quiet flat line
 * when [values] is null. [lit] (shares of the width) are drawn full; with any lit, the rest is dimmed. The bars are worked out
 * once for a size and its sound.
 */
@Composable
internal fun SoundBars(values: FloatArray?, modifier: Modifier, color: Color = T.primary, lit: List<ClosedFloatingPointRange<Float>> = emptyList()) {
    // the bars for each number of them this sound has been drawn at: a long recording is gone through once
    val buckets = remember(values) { HashMap<Int, FloatArray>(2) }
    Spacer(modifier.clearAndSetSemantics { }.drawWithCache {
        val mid = size.height / 2
        if (values == null || values.isEmpty()) return@drawWithCache onDrawBehind {
            drawLine(color.copy(alpha = 0.35f), Offset(0f, mid), Offset(size.width, mid), strokeWidth = 2.dp.toPx())
        }
        val m = barMeasure(density)
        val n = m.count(size.width)
        val b = buckets.getOrPut(n) { bucketPeaks(values, n) }
        val top = (b.maxOrNull() ?: 0f).takeIf { it > 0f } ?: 1f
        val left = m.left(size.width, n)
        onDrawBehind {
            for (k in 0 until n) {
                val on = lit.isEmpty() || lit.any { (k + 0.5f) / n in it }
                // where nothing is known: a thin dim line, not the dots of quiet sound
                if (b[k] < 0f) drawLine(color.copy(alpha = 0.3f), Offset(left + k * m.pitch - (m.pitch - m.width), mid), Offset(left + (k + 1) * m.pitch, mid), strokeWidth = 1.dp.toPx())
                else soundBar(left + k * m.pitch, mid, (b[k] / top).coerceIn(0.06f, 1f) * size.height, m.width, if (on) color else color.copy(alpha = 0.5f))
            }
        }
    })
}

/** The plain facts about a clip's video for [videoCard], from what the app knows of it. */
internal fun videoFacts(canExtract: Boolean, controller: Boolean, onPhone: PhoneVideo?, coming: PhoneVideos.Coming?, change: VideoEdit.Change?,
                        job: VideoJob?, outdated: Boolean, wanted: PhoneVideos.Wanted?, queue: QueuePlace? = null, startMs: Long = 0,
                        cutNow: String? = null, noRetry: Boolean = false, asked: Boolean = false, noRoom: Long = 0, notRecorded: String? = null, unrecorded: Long = 0,
                        listener: Boolean = false, away: Boolean = false): VideoFacts {
    // the clip was changed since the wish: on this phone, or the job there is of another cut than the one asked for
    val changedSince = wanted != null && (wanted.mine.isNotEmpty() && cutNow != null && cutNow != wanted.mine ||
        job != null && wanted.cut.isNotEmpty() && wanted.cut != dev.sharptalons.obsdirector.core.Wishes.ANY && !dev.sharptalons.obsdirector.core.VideoQueue.sameCut(job, wanted.cut))
    // only what a new cut from the recording can put right: not sound OBS wasn't recording
    val cutAgain = change?.takeIf { it.removed.isNotEmpty() || it.missing.isNotEmpty() }
    return VideoFacts(
    canExtract = canExtract, noRetry = noRetry, controller = controller, onPhone = onPhone != null, quality = onPhone?.said.orEmpty(), bytes = onPhone?.bytes ?: 0,
    edited = onPhone?.additions?.isNotEmpty() == true, downloading = coming != null, downloadFraction = coming?.fraction, downloadWords = coming?.words.orEmpty(),
    soundChanged = cutAgain != null, shrankMs = cutAgain?.shrank ?: 0, grewMs = cutAgain?.grew ?: 0,
    job = job?.state, detail = job?.detail.orEmpty(), progress = job?.progress ?: 0.0, error = job?.error.orEmpty(), jobOutdated = outdated, wanted = wanted != null, queue = queue,
    wantedSize = wanted?.let { dev.sharptalons.obsdirector.core.VideoSizes.label(dev.sharptalons.obsdirector.core.VideoSizes.effective(it.asked, job?.video)) }.orEmpty(),
    errorCode = job?.errorCode.orEmpty(), startMs = startMs, asked = asked, noRoom = noRoom,
    warning = job?.warning.orEmpty(), missing = job?.let { missingWords(it.warning, it.missing) }, notRecorded = notRecorded, unrecorded = unrecorded,
    changedSince = changedSince, listener = listener, away = away,
    // a wish for a video this phone has, and a job of the cut it asked for that isn't the one here. With the PC away no job
    // may be known: an update's wish still stands
    updating = onPhone != null && wanted != null && !changedSince && if (job == null) away && wanted.replaces.isNotEmpty()
        else job.state != "cancelled" && job.id != onPhone.job && dev.sharptalons.obsdirector.core.VideoQueue.sameCut(job, wanted.cut))
}

/** "0:40 of this clip wasn't recorded…" for clip [c] of entry [r], by the stretches OBS was recording (the live ones while it goes on). */
internal fun notRecordedNow(r: Recording, c: Clip): String? {
    val spans = dev.sharptalons.obsdirector.core.Director.liveSpans(r.file) ?: r.obsSpans()
    // the video is cut from the one recording the clip belongs to: what another recording holds isn't in it either
    val home = dev.sharptalons.obsdirector.core.homeOf(c, spans) ?: return notRecordedWords(notRecordedMs(c, spans))
    val ms = notRecordedMs(c, spans.filter { it.file == home })
    return notRecordedWords(ms, ms != notRecordedMs(c, spans))
}

/** Whether some of what [file]'s video of clip [c] lacks was recorded after all, in another recording. */
internal fun elsewhere(r: Recording, c: Clip, file: String): Boolean {
    val spans = dev.sharptalons.obsdirector.core.Director.liveSpans(r.file) ?: r.obsSpans()
    return notRecordedMs(c, spans.filter { it.file == file }) != notRecordedMs(c, spans)
}

/**
 * [unrecordedInVideo] for the video of clip [clipId]: the one on this phone, else the PC's finished [job]. A downloaded video
 * whose job the PC no longer lists is known by the cut kept with it.
 */
internal fun unrecordedNow(file: String, clipId: String, job: VideoJob?, onPhone: PhoneVideo? = null): Long {
    val made = if (onPhone == null) job?.takeIf { it.done } else Booth.jobs.value.firstOrNull { it.id == onPhone.job }
    if (made == null && onPhone == null) return 0
    val recs = ClipStore.recordings.value
    val note = recs.firstNotNullOfOrNull { r -> r.clips.firstOrNull { it.id == clipId } }?.note.orEmpty()
    return unrecordedInVideo(recs, file, clipId, { Director.liveSpans(it.file) ?: it.obsSpans() }) { cut ->
        if (made != null) VideoQueue.sameCut(made, cut)
        else onPhone!!.let { v ->
            val made = VideoQueue.cut(Clip(clipId, v.fromMs, v.toMs, skips = v.skips))
            dev.sharptalons.obsdirector.core.Moved.same(clipId, cut, made) && (v.sig.isEmpty() || v.sig == VideoQueue.signature(made, note)) }
    }
}

/** "0:45 missing" of a finished video: by the PC's warning, else by what of the clip was never recorded. */
internal fun missingNow(job: VideoJob): String? =
    if (job.warning.isNotBlank()) missingWords(job.warning, job.missing) else unrecordedShort(unrecordedNow(job.file, job.clipId, job))

/** A state's colour: its words, bar and button. */
internal fun toneInk(t: VideoTone): Color = when (t) {
    VideoTone.OK -> T.positive; VideoTone.AMBER -> T.warning; VideoTone.RED -> T.negative; VideoTone.BLUE -> T.primary; VideoTone.PLAIN -> T.text
}

/** A page's one button in a row or card: bright, tonal, amber or red; [name] is its whole name for TalkBack. */
@Composable
internal fun PagePill(label: String, name: String = label, tone: VideoTone = VideoTone.PLAIN, bright: Boolean = false, icon: ImageVector? = null,
                      enabled: Boolean = true, onClick: () -> Unit) {
    val (bg, ink) = when {
        !enabled -> T.raised to T.muted
        tone == VideoTone.AMBER -> T.warning to Tints.amber.bg
        bright -> T.primary to T.onPrimary
        else -> T.secondaryContainer to T.onSecondaryContainer
    }
    Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(bg)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = name }
        .padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        if (icon != null) Icon(icon, null, tint = ink, modifier = Modifier.size(20.dp))
        Text(label, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = ink))
    }
}

/**
 * The video card: the only place on the clip's page that speaks of its video. Its title, one line, at most one button (and
 * "Extract video again" as a text button when that is offered too), and the two-part bar: extracted, then on this phone.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun VideoCardView(card: VideoCard, onButton: () -> Unit, onAgain: () -> Unit, onSecond: () -> Unit = {},
                           /** a key that can't be used, greyed: where this clip has no video to get */
                           off: String? = null) {
    var details by rememberSaveable { mutableStateOf(false) }
    val ink = toneInk(card.tone)
    val big = bigText()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(T.surface).padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 14.dp)
        .semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val text: @Composable (Modifier) -> Unit = { m ->
            Column(m.semantics(mergeDescendants = true) { }) {
                Text(card.title, style = Type.bodyLarge.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                    color = if (card.tone == VideoTone.AMBER || card.tone == VideoTone.RED) ink else T.text))
                Text(card.line, style = Type.body.copy(color = T.text2))
            }
        }
        // a longer key, or one that goes with a second, has a line of its own under the words
        val wide = card.button != null && !card.quiet && (card.act == VideoAct.WHEN_READY || card.step == VideoStep.FAILED || card.second != null)
        val end: @Composable () -> Unit = {
            if (off != null) PagePill(off, enabled = false) {}
            else if (card.button != null && !wide && !card.quiet) PagePill(card.button, card.buttonName ?: card.button, card.tone,
                bright = card.act == VideoAct.EXTRACT || card.act == VideoAct.DOWNLOAD, onClick = onButton)
            else if (card.percent != null) Text(card.percent, style = Type.lead.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = ink, fontFeatureSettings = "tnum"))
        }
        if (big) { text(Modifier.fillMaxWidth()); Box(Modifier.align(Alignment.End)) { end() } }
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { text(Modifier.weight(1f)); end() }
        card.warn?.let { WarnLine(it) }
        card.note?.takeIf { card.step != VideoStep.COMING }?.let {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.FileDownload, null, tint = T.primary, modifier = Modifier.size(18.dp))
                Text(it, style = Type.body.copy(fontWeight = FontWeight.Medium, color = T.primary))
            }
        }
        if (wide) Box(Modifier.fillMaxWidth().padding(end = 4.dp), propagateMinConstraints = true) {
            PagePill(card.button!!, card.buttonName ?: card.button, card.tone, bright = card.step != VideoStep.FAILED, onClick = onButton)
        }
        // the quiet keys side by side (one under the other where they don't fit)
        val quiet = card.button != null && card.quiet
        if (quiet || card.second != null) androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            if (quiet) QuietKey(card.button!!, card.buttonName ?: card.button, onButton)
            card.second?.let { QuietKey(it, card.secondName ?: it, onSecond) }
        }
        // the two-part bar: how far the video is extracted on the PC, and how far it is on this phone
        if (off == null && card.step != VideoStep.COMING && card.step != VideoStep.FAILED) Row(Modifier.fillMaxWidth().padding(top = 2.dp, end = 4.dp).semantics(mergeDescendants = true) {
            stateDescription = "${card.extractedLabel} ${(card.extracted * 100).toInt()}%, ${card.phoneLabel} ${(card.toPhone * 100).toInt()}%"
        }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BarPart(card.extracted, card.extractedLabel, if (card.step == VideoStep.EXTRACTING || card.step == VideoStep.WAITING || card.step == VideoStep.UPDATING && card.tone != VideoTone.AMBER) T.primary
                else if (card.tone == VideoTone.AMBER || card.tone == VideoTone.RED) ink else T.positive, Modifier.weight(1f))
            BarPart(card.toPhone, card.phoneLabel, if (card.step == VideoStep.DOWNLOADING) T.primary else if (card.tone == VideoTone.AMBER) ink else T.positive, Modifier.weight(1f))
        }
        if (card.again) QuietKey("Extract video again", "Extract video again", onAgain)
        if (card.details != null) QuietKey("Details", "Details of what went wrong") { details = true }
    }
    if (details && card.details != null) FailureDetails(card.details) { details = false }
}

/** What a video lacks, or will lack, in amber. */
@Composable
internal fun WarnLine(words: String) {
    Row(Modifier.semantics(mergeDescendants = true) { }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Icons.Outlined.WarningAmber, null, tint = T.warning, modifier = Modifier.padding(top = 1.dp).size(18.dp))
        Text(words, style = Type.body.copy(fontWeight = FontWeight.Medium, color = T.warning))
    }
}

/** A card's quiet text key, 48 dp to touch. */
@Composable
private fun QuietKey(label: String, name: String, onClick: () -> Unit) {
    Text(label, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary),
        modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = name }.padding(horizontal = 4.dp, vertical = 14.dp))
}

/** What the PC's tools wrote when a video failed, for whoever looks after the PC: to read or copy. */
@Composable
internal fun FailureDetails(text: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    BoxSheet("Details", "What the PC wrote.", onClose = onDismiss, closeName = "Close Details",
        main = BoxKey("Copy", Icons.Outlined.ContentCopy) {
            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
            clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("OBS Director", text))
            // Android 13 on says so itself
            if (android.os.Build.VERSION.SDK_INT < 33) dev.sharptalons.obsdirector.core.Director.toast("Copied.")
            onDismiss()
        }) {
        SelectionContainer { Text(text, style = Type.meta.copy(color = T.text2)) }
    }
}

@Composable
private fun BarPart(fraction: Float, label: String, color: Color, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(T.raised)) {
            if (fraction > 0f) Box(Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).height(5.dp).clip(RoundedCornerShape(3.dp)).background(color))
        }
        Text(label, style = Type.meta.copy(color = if (fraction >= 1f) color else T.text2))
    }
}

/** A spinner the size of an icon, for a row that is working. */
@Composable
internal fun RowSpinner(color: Color) = CircularProgressIndicator(Modifier.size(22.dp), color = color, strokeWidth = 2.5.dp)
