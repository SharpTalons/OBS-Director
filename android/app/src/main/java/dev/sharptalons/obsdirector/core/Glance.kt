package dev.sharptalons.obsdirector.core

/**
 * The plain decisions behind Monitor, Stage mode, Stream and PC, Settings and Files: which figures
 * need a look, what the verdict is, what the clip dock says, what a search finds, how storage
 * splits. No Compose here, so each rule is tested on its own (GlanceTest).
 */

/** How a figure should look: fine (plain), a look (amber), act (red), or quiet (old figures without a connection). */
enum class Look { FINE, AMBER, RED, QUIET }

/** One of Monitor's four fact cells. [words] is the second line an amber or red cell gives; [group] is where on Stream and PC it opens. */
data class Fact(val label: String, val value: String, val look: Look, val words: String?, val group: String)

/** What Monitor's facts are made from: today's figures and today's limits from Settings. */
data class FactsIn(
    val lost: Boolean,
    val streamActive: Boolean,
    val streamMs: Long,
    val dropped: Int,
    val droppedLastMinute: Int?,
    val dropsPerMinute: Int,
    val diskHoursLeft: Double?,
    val diskHoursAlert: Int,
    val phoneFreeBytes: Long,
    val phoneTotalBytes: Long,
    /** connected, but OBS isn't open on the PC: what only OBS knows has no figure now, not the last one seen */
    val obsClosed: Boolean = false,
    /** OBS's state has been heard on this connection; before that its figures are unknown */
    val known: Boolean = true,
)

private const val GB = 1L shl 30
private const val PHONE_LOW = 1L shl 30
private const val PHONE_VERY_LOW = 300L shl 20

/** "1.5 h", "41 h"; past 100 h the bitrate estimate means little, so "100+ h". */
fun hoursText(h: Double): String = when { h > 100 -> "100+ h"; h >= 10 -> "%.0f h".format(h); else -> "%.1f h".format(h) }

/** Whether the phone's Wi-Fi can be judged: sound has run on this connection (the delay is measured, not 0) and it isn't lost. */
fun wifiKnown(latencyMs: Int, lost: Boolean): Boolean = !lost && latencyMs > 0

fun bytesText(bytes: Long): String = when {
    bytes >= 10 * GB -> "%.0f GB".format(bytes / GB.toDouble())
    bytes >= GB -> "%.1f GB".format(bytes / GB.toDouble())
    else -> "${bytes shr 20} MB"
}

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** Stream, Dropped, PC disk, This phone: coloured only past today's limits; all quiet while the connection is lost. */
fun monitorFacts(f: FactsIn): List<Fact> {
    val dropsBad = (f.droppedLastMinute ?: 0) > f.dropsPerMinute
    val diskBad = f.diskHoursLeft != null && f.diskHoursLeft < f.diskHoursAlert
    val phoneKnown = f.phoneTotalBytes > 0
    val phoneLook = when { !phoneKnown -> Look.FINE; f.phoneFreeBytes < PHONE_VERY_LOW -> Look.RED; f.phoneFreeBytes < PHONE_LOW -> Look.AMBER; else -> Look.FINE }
    // the PC's figures are old without a connection: shown, but quiet
    fun q(l: Look) = if (f.lost) Look.QUIET else l
    // OBS closed, or not heard yet on this connection: the stream's time, its drops and the disk would be stale or another PC's figures
    if (f.obsClosed || !f.known) return listOf(Fact("Stream", "–", q(Look.FINE), null, "stream"), Fact("Dropped", "–", q(Look.FINE), null, "stream"),
        Fact("PC disk", "–", q(Look.FINE), null, "pc"), phoneFact(f, phoneKnown, phoneLook))
    return listOf(
        Fact("Stream", if (f.streamActive) clock(f.streamMs) else "Off air", q(Look.FINE), null, "stream"),
        Fact("Dropped", if (f.streamActive) "${f.dropped}" else "–", q(if (dropsBad) Look.AMBER else Look.FINE),
            if (dropsBad && !f.lost) "${f.droppedLastMinute} last minute" else null, "stream"),
        Fact("PC disk", f.diskHoursLeft?.let { hoursText(it) } ?: "–", q(if (diskBad) Look.AMBER else Look.FINE),
            if (diskBad && !f.lost) "Nearly full" else null, "pc"),
        phoneFact(f, phoneKnown, phoneLook),
    )
}

// the phone's own room is read on the phone, so it stays live without a connection or OBS
private fun phoneFact(f: FactsIn, known: Boolean, look: Look) = Fact("This phone", if (known) bytesText(f.phoneFreeBytes) else "–", look,
    when (look) { Look.RED -> "Almost full"; Look.AMBER -> "Running low"; else -> null }, "phone")

// ----------------------------------------------------------------------------------- Stream and PC

/** What Stream and PC's figures are made from. */
data class HealthIn(
    val connected: Boolean,
    val lost: Boolean,
    val streamActive: Boolean,
    val streamMs: Long,
    val dropped: Int,
    val totalFrames: Int,
    val droppedLastMinute: Int?,
    val dropsPerMinute: Int,
    val congestion: Double,
    val cpu: Double,
    val renderLag: Long,
    val encodeLag: Long,
    val diskHoursLeft: Double?,
    val diskHoursAlert: Int,
    val latencyMs: Int,
    val dropouts: Int,
    val plugin: String,
    val app: String,
    val phoneFreeBytes: Long = Long.MAX_VALUE,
    /** connected, but OBS isn't open: the stream and the PC's figures are unknown, only this phone's are judged */
    val obsClosed: Boolean = false,
)

/** One thing that needs a look: its words, what to do, the group and row it is in, and the alert it matches (for "Tell the desk"). */
data class Problem(val look: Look, val title: String, val todo: String, val group: String, val row: String, val alertId: String? = null)

/** The card at the top of Stream and PC: [problems] worst first; empty means fine, or [quiet] says why nothing is judged. */
data class Verdict(val title: String, val line: String, val look: Look, val problems: List<Problem>, val quiet: Boolean = false) {
    /** the look of a row on the page: the same colour as the problem it caused, if any */
    fun lookOf(row: String): Look = problems.firstOrNull { it.row == row }?.look ?: Look.FINE
}

fun wifiLook(dropouts: Int, latencyMs: Int): Look = when {
    dropouts == 0 && latencyMs < 150 -> Look.FINE
    dropouts <= 3 -> Look.AMBER
    else -> Look.RED
}

fun congestionWord(c: Double): String = when { c < 0.1 -> "Low"; c < 0.5 -> "Some"; else -> "High" }

fun streamVerdict(h: HealthIn): Verdict {
    if (!h.connected && !h.lost) return Verdict("Not connected", "Connect to the OBS PC to see the stream and the PC.", Look.QUIET, emptyList(), quiet = true)
    if (h.lost) return Verdict("No connection to the PC", "These are the last figures seen. They update when the connection is back.", Look.QUIET, emptyList(), quiet = true)
    val p = mutableListOf<Problem>()
    if (h.streamActive && !h.obsClosed) {
        val d = h.droppedLastMinute
        if (d != null && d > h.dropsPerMinute) p += Problem(Look.AMBER, "The stream is dropping frames",
            "$d in the last minute. Lower the bitrate, or check the PC's internet.", "stream", "dropped", "drops")
        if (h.congestion >= 0.5) p += Problem(Look.RED, "The stream's connection is congested", "Lower the bitrate in OBS, or free up the venue's internet.", "stream", "congestion")
        else if (h.congestion >= 0.1) p += Problem(Look.AMBER, "Some congestion on the stream", "Keep an eye on it; lower the bitrate if it grows.", "stream", "congestion")
    }
    if (!h.obsClosed) {
    if (h.cpu >= 70) p += Problem(Look.AMBER, "The PC's processor is busy", "%.0f%% in use. Close other programs on the PC.".format(h.cpu), "pc", "cpu")
    if (h.renderLag > 0) p += Problem(Look.AMBER, "OBS is missing frames while drawing", "${h.renderLag} frames. Fewer sources or a lower canvas size help.", "pc", "render")
    if (h.encodeLag > 0) p += Problem(Look.AMBER, "The encoder can't keep up", "${h.encodeLag} frames. Lower the output size or use the hardware encoder.", "pc", "encoder")
    if (h.diskHoursLeft != null && h.diskHoursLeft < h.diskHoursAlert) p += Problem(Look.AMBER, "The PC's disk is nearly full",
        "About ${hoursText(h.diskHoursLeft)} of recording left. Free some space on the PC.", "pc", "disk", "disk")
    }
    if (wifiKnown(h.latencyMs, h.lost) || h.dropouts > 0) when (wifiLook(h.dropouts, h.latencyMs)) {
        Look.RED -> p += Problem(Look.RED, "This phone's Wi-Fi is poor", "The sound keeps breaking up. Move closer to the router.", "phone", "wifi")
        Look.AMBER -> p += Problem(Look.AMBER, "This phone's Wi-Fi is weak", "Move closer to the router.", "phone", "wifi")
        else -> {}
    }
    if (h.plugin.isNotBlank() && h.plugin != h.app) p += Problem(Look.AMBER, "The plugin and the app differ",
        "The plugin is ${h.plugin}, this app ${h.app}. Install both from the same release.", "phone", "versions")
    if (h.phoneFreeBytes < PHONE_LOW) p += Problem(if (h.phoneFreeBytes < PHONE_VERY_LOW) Look.RED else Look.AMBER, "This phone is running out of space",
        "${bytesText(h.phoneFreeBytes)} left. Delete old sessions in Recordings.", "phone", "space")
    // worst first; equal ones keep the page's order
    val sorted = p.sortedBy { if (it.look == Look.RED) 0 else 1 }
    if (sorted.isNotEmpty()) return Verdict(sorted[0].title, sorted[0].todo, sorted[0].look, sorted)
    if (h.obsClosed) return Verdict("OBS is closed", "Open OBS on the PC to see the stream and the PC. This phone looks fine.", Look.QUIET, emptyList(), quiet = true)
    if (!h.streamActive) return Verdict("Off air", "OBS isn't streaming. The PC and this phone look fine.", Look.FINE, emptyList(), quiet = true)
    val pct = if (h.totalFrames > 0) h.dropped * 100.0 / h.totalFrames else 0.0
    return Verdict("Everything looks fine", "Live for ${clock(h.streamMs)}, " + (if (h.dropped == 0) "nothing dropped" else "${h.dropped} dropped (%.1f%%)".format(pct)), Look.FINE, emptyList())
}

// ----------------------------------------------------------------------------------- clip dock

/** What the dock can offer beside its line. */
enum class DockAction(val label: String) { KEEP_GOING("Keep going"), CANCEL("Cancel"), UNDO("Undo"), ADD_NOTE("Add note") }

data class DockLine(val text: String, val action: DockAction?, val amber: Boolean = false)

/** Why a clip now would be sound only: OBS isn't recording, or the recording is paused. */
enum class NoVideo { NOT_RECORDING, PAUSED }

/** Null while the recording runs, and whenever that isn't known: not connected, OBS closed, or no status from OBS yet. */
fun noVideo(connected: Boolean, obsClosed: Boolean, statusSeen: Boolean, recActive: Boolean, recPaused: Boolean): NoVideo? = when {
    !connected || obsClosed || !statusSeen -> null
    !recActive -> NoVideo.NOT_RECORDING
    recPaused -> NoVideo.PAUSED
    else -> null
}

/** What is said of it: before a clip, or with [running] (its name) while one runs. */
fun soundOnlyWords(why: NoVideo, running: String? = null): String = when (why) {
    NoVideo.NOT_RECORDING -> if (running != null) "$running · sound only, OBS isn't recording" else "OBS isn't recording. A clip now is sound only, with no video."
    NoVideo.PAUSED -> if (running != null) "$running · sound only, the recording is paused" else "The recording is paused. A clip now is sound only until it goes on."
}

data class DockIn(
    val running: Boolean,
    val stillMin: Int,
    val nextName: String,
    val startedAt: String,
    val undoable: Boolean,
    val notePending: Boolean,
    val saved: String?,
    val connected: Boolean,
    val lost: Boolean,
    val pcName: String,
    val obsClosed: Boolean,
    val hasSession: Boolean,
    val noVideo: NoVideo? = null,
)

/** The dock's one line: today's Clipping() lines, first that fits. */
fun dockLine(d: DockIn): DockLine = when {
    d.running && d.stillMin > 0 -> DockLine("Still clipping? ${d.stillMin} min so far", DockAction.KEEP_GOING, amber = true)
    d.running && d.noVideo != null -> DockLine(soundOnlyWords(d.noVideo, d.nextName), DockAction.CANCEL, amber = true)
    d.running -> DockLine("${d.nextName} started at ${d.startedAt}", DockAction.CANCEL)
    d.undoable -> DockLine("Clip cancelled", DockAction.UNDO)
    d.notePending -> DockLine(d.saved ?: "Clip saved", DockAction.ADD_NOTE)
    d.saved != null -> DockLine(d.saved, null)
    d.lost -> DockLine("No connection to ${d.pcName}. Your clips are safe here.", null, amber = true)
    !d.connected -> DockLine("Not connected. Clips start once this phone is connected.", null)
    d.obsClosed -> DockLine("OBS is closed. Clipping comes back when OBS opens.", null)
    !d.hasSession -> DockLine("Waiting for OBS", null)
    d.noVideo != null -> DockLine(soundOnlyWords(d.noVideo), null, amber = true)
    else -> DockLine("${d.nextName} starts at your tap", null)
}

/** [dockLine] for the pill beside Start clip: null when all it would say is that the next clip waits for a tap. */
fun dockSays(d: DockIn): DockLine? = dockLine(d).takeIf { d.running || d.undoable || d.notePending || d.saved != null || d.lost || !d.connected || d.obsClosed || !d.hasSession || d.noVideo != null }

/** How long after Start clip an End from the same key is ignored: Start and End share the place, so a shaky double tap would save a 1 s clip. */
const val END_GUARD_MS = 700L

/** Whether a tap on End at [now] comes too soon after the same key started the clip at [startTapAt] (0: not started by a tap). */
fun endTooSoon(startTapAt: Long, now: Long): Boolean = startTapAt > 0 && now >= startTapAt && now - startTapAt < END_GUARD_MS

/** After End, a Start from the same place within this long is the same double tap, not a new clip. */
const val START_GUARD_MS = 700L

/** A second Clip that within this long is the same double tap: one moment, one clip. */
const val CLIP_THAT_GUARD_MS = 1000L

fun startTooSoon(endTapAt: Long, now: Long): Boolean = endTapAt > 0 && now >= endTapAt && now - endTapAt < START_GUARD_MS

fun clipThatTooSoon(lastAt: Long, now: Long): Boolean = lastAt > 0 && now >= lastAt && now - lastAt < CLIP_THAT_GUARD_MS

/** Stage mode's line under the meter. */
fun stageLine(running: Boolean, stillMin: Int, startedLine: String, notePendingLength: String?, saved: String?, clipsSoFar: Int, lastLength: String?, noVideo: NoVideo? = null, name: String = ""): String = when {
    running && stillMin > 0 -> "Still clipping? $stillMin min so far"
    running -> if (noVideo != null) soundOnlyWords(noVideo, name) else startedLine
    notePendingLength != null -> "$notePendingLength saved · note it later in Recordings"
    saved != null -> saved
    noVideo != null -> soundOnlyWords(noVideo)
    else -> (if (clipsSoFar == 1) "1 clip so far" else "$clipsSoFar clips so far") + (lastLength?.let { " · last one saved $it" } ?: "")
}

// ----------------------------------------------------------------------------------- sound strip

/** The loudness values (one per [stepMs]) covering [fromMs]..[toMs], clamped to the [size] there are; empty when none. */
fun envelopeRange(fromMs: Long, toMs: Long, size: Int, stepMs: Long = 100): IntRange {
    if (size <= 0) return IntRange.EMPTY
    val a = (fromMs.coerceAtLeast(0) / stepMs).toInt().coerceIn(0, size)
    val b = (toMs.coerceAtLeast(0) / stepMs).toInt().coerceIn(0, size - 1)
    return if (b < a) IntRange.EMPTY else a..b
}

/** A lit clip on Monitor's sound strip: its share of the strip's width (0 = oldest edge, 1 = now). */
data class StripMark(val id: String, val number: Int, val from: Float, val to: Float, val running: Boolean)

/** Clips inside the last [windowMs] before [nowMs] (session time), plus the running one growing to now. */
fun stripMarks(clips: List<Clip>, runningFrom: Long?, nowMs: Long, windowMs: Long, runningNumber: Int = 0): List<StripMark> {
    val start = nowMs - windowMs
    fun f(t: Long) = ((t - start).toFloat() / windowMs).coerceIn(0f, 1f)
    val done = clips.filter { it.endMs > start && it.startMs < nowMs }.map { StripMark(it.id, it.number, f(it.startMs), f(it.endMs), false) }
    val run = runningFrom?.let { if (nowMs > start) StripMark("running", runningNumber, f(it), 1f, true) else null }
    return done + listOfNotNull(run)
}

/** The lit clip under a tap at [x] (0..1), the nearest within [slop] when none is right under it. */
fun stripHit(marks: List<StripMark>, x: Float, slop: Float): StripMark? =
    marks.filter { !it.running }.firstOrNull { x in it.from..it.to }
        ?: marks.filter { !it.running }.minByOrNull { minOf(kotlin.math.abs(x - it.from), kotlin.math.abs(x - it.to)) }
            ?.takeIf { minOf(kotlin.math.abs(x - it.from), kotlin.math.abs(x - it.to)) <= slop }

// ----------------------------------------------------------------------------------- settings search

/** A setting as search knows it: its page, its name, how it is set, and other words for it. */
data class SettingWords(val id: String, val page: String, val label: String, val value: String = "", val words: String = "")

/** A found setting with where the words are in its name (to light them). */
data class SettingHit(val s: SettingWords, val inLabel: List<IntRange>)

fun searchSettings(all: List<SettingWords>, query: String): List<SettingHit> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    val terms = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
    return all.filter { s ->
        val hay = (s.label + " " + s.value + " " + s.page + " " + s.words).lowercase()
        terms.all { hay.contains(it) }
    }.map { s -> SettingHit(s, ranges(s.label, terms)) }
}

/** Where each term stands in [text], case aside, for lighting it. */
fun ranges(text: String, terms: List<String>): List<IntRange> {
    val low = text.lowercase()
    val out = mutableListOf<IntRange>()
    for (t in terms) {
        var i = low.indexOf(t)
        while (i >= 0 && t.isNotEmpty()) { out += i until i + t.length; i = low.indexOf(t, i + t.length) }
    }
    return out.sortedBy { it.first }
}

// ----------------------------------------------------------------------------------- storage

/** How much each kind of OBS Director's own storage holds, in bytes. */
data class StoreSizes(val videos: Long, val sessions: Long, val clips: Long, val studio: Long, val lists: Long)

/** One kind on Files and storage: [share] of the total, for the bar. */
data class StoreKind(val id: String, val name: String, val line: String, val bytes: Long, val share: Float)

fun storageByKind(s: StoreSizes, keepDays: Int): List<StoreKind> {
    val total = (s.videos + s.sessions + s.clips + s.studio + s.lists).coerceAtLeast(0)
    fun share(b: Long) = if (total <= 0) 0f else b.toFloat() / total
    return listOf(
        StoreKind("videos", "Videos", "Extracted and made videos", s.videos, share(s.videos)),
        StoreKind("sessions", "Sessions", "Full session sound" + if (keepDays > 0) ", deleted after $keepDays days" else ", kept until you delete it", s.sessions, share(s.sessions)),
        StoreKind("clips", "Clips", "Each clip's own sound", s.clips, share(s.clips)),
        StoreKind("studio", "Clip Studio", "Photos, music and the plain videos it keeps", s.studio, share(s.studio)),
        StoreKind("lists", "Clip lists", "Lists you sent or saved", s.lists, share(s.lists)),
    )
}

/** A size on the Files page, in the units the rest of the app uses ([bytesText]); small ones in KB, nothing as "Empty". */
fun sizeWords(bytes: Long): String = when {
    bytes >= 1L shl 20 -> bytesText(bytes)
    bytes > 0 -> "${maxOf(1, bytes shr 10)} KB"
    else -> "Empty"
}
