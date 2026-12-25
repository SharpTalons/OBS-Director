package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.core.VideoQueue
import dev.sharptalons.obsdirector.core.Booth
import dev.sharptalons.obsdirector.core.BoothClip
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Overlap
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.VideoJob
import dev.sharptalons.obsdirector.core.VideoRequest

/*
 * The booth list and the real videos, on the phone: the OBS recording sheet's Booth list
 * section, the clip sheet's Suggest to the booth and Extract video using clip, and the controller's
 * approvals. The list itself lives on the PC (core/Booth.kt).
 */

/** A video's state in a few words, with its tone; null for no video. */
internal fun videoWords(j: VideoJob?, clipSig: String?): Pair<String, Tint>? = when {
    j == null -> null
    j.state == "done" && clipSig != null && j.sig.isNotEmpty() && j.sig != clipSig -> "Changed since the video" to Tints.amber
    j.state == "done" -> "Video ready" to Tints.ok
    j.state == "cutting" -> "Cutting ${(j.progress * 100).toInt()}%" to Tints.blue
    j.state == "checking" -> "Checking the video" to Tints.blue
    j.state == "failed" -> "Video didn't work" to Tints.rec
    j.state == "missing" -> "Recording not found on the PC" to Tints.rec
    j.state == "paused" -> "In the queue · paused" to Tints.neutral
    j.whenToMake == "after" -> "In the queue · after the service" to Tints.neutral
    else -> "In the queue" to Tints.neutral
}

/** A small tonal button for the booth's actions, 48 dp tall. */
@Composable
private fun BoothButton(label: String, icon: ImageVector? = null, strong: Boolean = false, onClick: () -> Unit) {
    val bg = if (strong) T.primary else T.secondaryContainer
    val ink = if (strong) T.onPrimary else T.onSecondaryContainer
    Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(bg).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (icon != null) Icon(icon, null, tint = ink, modifier = Modifier.size(18.dp))
        Text(label, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = ink), maxLines = 1)
    }
}

/** The controller's yes or no on someone's request for a video. */
@Composable
private fun RequestCard(q: VideoRequest) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Tints.amber.bg).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("${q.by.ifBlank { "Someone" }} asks for the video of ${q.clip.name}", style = Type.row.copy(color = Tints.amber.ink))
        Text(BoothClock.span(q.clip.fromMs, q.clip.toMs) + " · " + clipLength(q.clip.keptMs) +
            (if (q.whenToMake == "after") " · after the service" else " · now"), style = Type.meta.copy(color = Tints.amber.ink))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BoothButton("Approve", Icons.Outlined.Check, strong = true) { Booth.decide(q.rid, true) }
            BoothButton("Decline", Icons.Outlined.Close) { Booth.decide(q.rid, false) }
        }
    }
}

/** Requests for videos waiting for this phone, the controller: at the top of Recordings. */
@Composable
internal fun VideoRequestsCard() {
    val controller by Director.canSendClipList.collectAsState()
    val requests by Booth.requests.collectAsState()
    if (!controller || requests.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (requests.size == 1) "1 video to approve" else "${requests.size} videos to approve",
            style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite })
        requests.forEach { RequestCard(it) }
    }
}

internal object BoothClock {
    fun hms(ms: Long): String { val s = ms / 1000; return "%02d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) }
    fun span(a: Long, b: Long) = hms(a) + " – " + hms(b)
}

/**
 * The booth list of OBS recording [file], on its sheet: every clip on it, who made it, where it
 * overlaps another, and its video. The controller accepts or dismisses suggestions, joins or
 * keeps one of two overlapping clips, and makes videos; the others can ask for a video.
 */
@Composable
internal fun BoothSection(file: String) {
    val available by Booth.available.collectAsState()
    if (!available) return
    LaunchedEffect(file) { Booth.load(file) }
    val lists by Booth.lists.collectAsState()
    val jobs by Booth.jobs.collectAsState()
    val requests by Booth.requests.collectAsState()
    val controller by Director.canSendClipList.collectAsState()
    val clips = lists[file] ?: return
    val live = clips.filter { it.state == "official" || it.state == "suggested" }
    val aside = clips.filter { it.state == "hidden" || it.state == "dismissed" }
    val overlaps = remember(clips) { Booth.overlaps(clips) }
    val videos = remember(jobs, file) { Booth.latestVideos(file, jobs) }
    var showAside by remember(file) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Groups, null, tint = T.text2, modifier = Modifier.size(20.dp))
            Text("Booth list", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium),
                modifier = Modifier.padding(start = 8.dp).weight(1f).semantics { heading() })
            Text(when (live.size) { 0 -> "No clips"; 1 -> "1 clip"; else -> "${live.size} clips" }, style = Type.meta.copy(color = T.text2))
        }
        Text(if (controller) "The clips the booth will use, from every device. Others' clips wait here as suggestions until you accept them."
            else "The clips the booth will use, kept on the PC. The controller decides on suggestions.", style = Type.support)
        if (controller) requests.filter { it.file == file }.forEach { RequestCard(it) }
        if (live.isEmpty()) Text("Nothing on it yet.", style = Type.meta.copy(color = T.muted))
        live.forEach { c -> BoothClipCard(file, c, overlaps[c.id].orEmpty(), videos[c.id], controller) }
        if (aside.isNotEmpty()) {
            Text((if (showAside) "Hide" else "Show") + " ${aside.size} put aside", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { showAside = !showAside }
                    .padding(horizontal = 4.dp, vertical = 14.dp))
            if (showAside) aside.forEach { c ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(T.sunken).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(c.name, style = Type.row.copy(color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text((if (c.state == "dismissed") "Not taken" else if (c.joinedInto.isNotEmpty()) "Joined into another clip" else "Put aside") +
                            " · " + c.by, style = Type.meta.copy(color = T.muted))
                    }
                    if (controller) BoothButton("Bring back") { Booth.setState(file, c.id, "official", "Back on the list.") }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoothClipCard(file: String, c: BoothClip, overlaps: List<Overlap>, video: VideoJob?, controller: Boolean) {
    var asking by remember { mutableStateOf(false) }
    val settings by Prefs.settings.collectAsState()
    val mine = c.byId == settings.deviceId
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(T.surfaceHigh).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(if (c.state == "suggested") Tints.amber.bg else T.primaryContainer),
                contentAlignment = Alignment.Center) {
                Text("${c.n}", style = Type.body.copy(fontWeight = FontWeight.Bold, color = if (c.state == "suggested") Tints.amber.ink else T.onPrimaryContainer))
            }
            Column(Modifier.weight(1f)) {
                Text(c.title.ifBlank { "Clip ${c.n}" }, style = Type.row, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text((if (mine) "You" else c.by.ifBlank { "Someone" }) + " · " + BoothClock.span(c.fromMs, c.toMs) + " · " + clipLength(c.keptMs) +
                    if (c.skips.isNotEmpty()) " · ${c.skips.size} cut out" else "", style = Type.meta.copy(color = T.text2))
            }
        }
        val labels = buildList {
            if (c.state == "suggested") add("Suggested" to Tints.amber)
            if (c.edited) add("Changed by ${if (mine) "you" else c.by.ifBlank { "its maker" }}" to Tints.amber)
            overlaps.forEach { o -> add((if (o.duplicate) "Same as Clip ${o.other.n}" else "Overlaps Clip ${o.other.n} by ${clipLength(o.ms)}") to
                if (o.duplicate) Tints.orange else Tints.neutral) }
            videoWords(video, c.sig)?.let { add(it) }
        }
        if (labels.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(6.dp)) { labels.forEach { (t, tint) -> SmallLabel(t, tint) } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (controller && c.state == "suggested") {
                BoothButton("Accept", Icons.Outlined.Check, strong = true) { Booth.setState(file, c.id, "official", "Accepted as Clip ${c.n}.") }
                BoothButton("Dismiss") { Booth.setState(file, c.id, "dismissed", "Not taken. It stays on ${c.by.ifBlank { "their" }} phone.") }
            }
            if (controller) overlaps.firstOrNull()?.let { o ->
                BoothButton("Join with Clip ${o.other.n}") { Booth.join(file, listOf(c.id, o.other.id)) }
                BoothButton("Keep only this") { Booth.setState(file, o.other.id, "hidden", "Clip ${o.other.n} put aside. Clip ${c.n} stays.") }
            }
            if (c.state == "official") {
                val again = video?.done == true && video.sig != c.sig
                val label = when { !controller -> "Ask for the video"; again -> "Extract again"; video?.done == true -> "Extract again"; else -> "Extract video" }
                if (video == null || video.done || video.state == "failed" || video.state == "missing")
                    BoothButton(label, Icons.Outlined.Movie, strong = controller && c.state == "official" && (video == null || again)) { asking = true }
            }
            if (controller && c.state == "official" && !mine) BoothButton("Put aside") { Booth.setState(file, c.id, "hidden", "${c.name} put aside.") }
        }
    }
    if (asking) ExtractSheet(file, c.n, Clip(c.id, c.fromMs, c.toMs), c.keptMs, Director.status.collectAsState().value.let { it.recActive && it.file == file }, controller,
        onGo = { now -> Booth.requestVideo(file, c.id, now, Clip(c.id, c.fromMs, c.toMs, note = c.title, number = c.n, skips = c.skips), personal = false) },
        onDismiss = { asking = false })
}

/**
 * On Clip info: where this clip stands with the booth (Put on the list or Suggest to the booth, accepted as
 * Clip 4…). Only for clips inside an OBS recording, on a PC with 0.18 on.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ClipBoothRow(r: Recording, c: Clip) {
    val available by Booth.available.collectAsState()
    if (!available) return
    val file = r.obsFiles().firstOrNull { f -> r.forObsFile(f).clips.any { it.id == c.id } } ?: return
    val fileClip = r.forObsFile(file).clips.first { it.id == c.id }
    LaunchedEffect(file) { Booth.load(file) }
    val lists by Booth.lists.collectAsState()
    val jobs by Booth.jobs.collectAsState()
    val controller by Director.canSendClipList.collectAsState()
    val onList = lists[file]?.firstOrNull { it.id == c.id }
    val video = Booth.latestVideos(file, jobs)[c.id]
    val status = when {
        onList == null && controller -> null
        onList == null -> if (c.suggested) "Suggested. Waiting for the PC to hear of it." else null
        onList.state == "official" -> "On the booth list as Clip ${onList.n}"
        onList.state == "suggested" -> "Suggested to the booth as Clip ${onList.n}. The controller decides."
        onList.state == "dismissed" -> "The controller didn't take it for the booth. It stays here."
        onList.joinedInto.isNotEmpty() -> "Joined into another clip on the booth list"
        else -> "Put aside on the booth list"
    }
    // a row of Clip info: where it stands on the booth list, and while it isn't on it a real button (Put on the list, or Suggest);
    // its video's state is the video card's alone
    val canAsk = onList == null && !(c.suggested && !controller)
    val edited = onList?.state == "official" && onList.edited
    ActionRow(if (canAsk) "Not on the booth list" else status ?: "Only on this phone",
        Icons.Outlined.Groups, tone = if (onList?.state == "official") Tints.ok else null,
        sub = when {
            edited -> "You changed it after the controller accepted it: the booth has your new times."
            // the video was made from the clip's own times: the list is only the booth's record for the editors
            canAsk && video?.done == true -> if (controller) "Not needed for the video. Adds it to the list the editors get." else "Not needed for the video. Asks the controller to add it."
            canAsk -> if (controller) null else "Only on this phone"
            onList?.state == "official" -> "The booth can see this clip"
            else -> null
        }, trailing = if (canAsk) (if (controller) "Put on the list" else "Suggest") else null, chevron = false,
        buttonName = if (controller) "Put on the booth list" else "Suggest to the booth",
        onClick = if (canAsk) ({ Booth.suggest(file, r.file, c, fileClip) }) else null)
}

/** The job that already stands for clip [fileClip] (in file times) of [file] as it is now: asking again would make nothing new. */
internal fun queuedJob(jobs: List<VideoJob>, lists: Map<String, List<BoothClip>>, file: String, fileClip: Clip): VideoJob? =
    VideoQueue.active(jobs, file, fileClip.id, lists[file]?.firstOrNull { it.id == fileClip.id }?.sig?.ifBlank { null } ?: VideoQueue.signature(fileClip))

/** A clip's original video on the PC, for the clip sheet's Extract video and Download to phone. */
internal class ClipVideo(val file: String, val fileClip: Clip, val job: VideoJob?, val official: Boolean, val n: Int?, val controller: Boolean) {
    /** the clip changed since its video was made */
    val changed get() = job?.done == true && fileSig != null && job.sig.isNotEmpty() && job.sig != fileSig
    internal var fileSig: String? = null
    fun request(now: Boolean) = Booth.requestVideo(file, fileClip.id, now, fileClip, personal = !official)
}

/** The clip's original video, or null when it has none to have (not in an OBS recording, or a PC without booth lists). */
@Composable
internal fun rememberClipVideo(r: Recording, c: Clip): ClipVideo? {
    val available by Booth.available.collectAsState()
    val lists by Booth.lists.collectAsState()
    val jobs by Booth.jobs.collectAsState()
    val controller by Director.canSendClipList.collectAsState()
    val file = remember(r, c.id) { r.obsFiles().firstOrNull { f -> r.forObsFile(f).clips.any { it.id == c.id } } }
    LaunchedEffect(file) { if (file != null) Booth.load(file) }
    if (!available || file == null) return null
    val fileClip = r.forObsFile(file).clips.firstOrNull { it.id == c.id } ?: return null
    val onList = lists[file]?.firstOrNull { it.id == c.id }
    return ClipVideo(file, fileClip, Booth.latestVideos(file, jobs)[c.id], onList?.state == "official", onList?.n, controller).also { it.fileSig = onList?.sig }
}
