package dev.sharptalons.obsdirector.core

import android.content.Context
import dev.sharptalons.obsdirector.audio.Align
import dev.sharptalons.obsdirector.audio.ClipAudio
import dev.sharptalons.obsdirector.audio.PcmCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import java.io.File

/**
 * Gives choppy clips the clean sound of the synced OBS copy.
 *
 * Once a recording is synced (from OBS's track 1), each stretch of a session it covers is lined
 * up with the phone's live copy ([Align]), once. Then every clip inside it that qualifies
 * ([ClipRepair.qualifies]: choppy, or every clip if Settings say so) has its sound put together
 * again: the OBS copy where it covers the clip, the live copy elsewhere, joined with a 5 ms
 * crossfade and kept, with its 10 s either side, as one .m4a in filesDir/repaired. Playing,
 * sharing, the Music folder and the trimmer all use it.
 *
 * The live copy is never deleted: it stays the clip's fallback, and the person can switch any
 * clip back to "Live sound". This runs again whenever a clip is made, trimmed or recovered, or a
 * recording becomes synced, off the main thread.
 */
@android.annotation.SuppressLint("StaticFieldLeak") // holds only the application context
object RepairManager {
    private const val ALIGN_WINDOW_MS = 20_000L
    private const val ALIGN_MARGIN_MS = 500
    private const val CROSSFADE_FRAMES = PcmCodec.RATE / 200 // 5 ms
    private const val CHUNK_FRAMES = PcmCodec.RATE * 10 // 10 s, a whole number of 100 ms steps

    // the application context, which lives as long as the app: not a leak
    @android.annotation.SuppressLint("StaticFieldLeak")
    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    val dir: File get() = File(app.filesDir, "repaired").apply { mkdirs() }

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    fun init(context: Context) {
        app = context.applicationContext
        scope.launch {
            combine(ClipStore.recordings, SyncManager.syncs, Prefs.settings) { _, _, _ -> }.debounce(2000).collect { wake.trySend(Unit) }
        }
        scope.launch { while (true) { wake.receive(); runCatching { pass() } } }
    }

    fun kick() { wake.trySend(Unit) }

    /** Files being made for a clip not saved yet ([ClipCopy]): not to be cleared away as unused. */
    private val held = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun hold(name: String) { held += name }
    fun release(names: Collection<String>) { held -= names.toSet() }

    /** The person chose: "live" or "obs". */
    fun choose(file: String, clipId: String, source: String) {
        ClipStore.update(file) { r -> r.copy(clips = r.clips.map { if (it.id == clipId) it.copy(sourceChosen = true, audioSource = source) else it }) }
        kick()
    }

    private suspend fun pass() {
        val syncs = SyncManager.syncs.value
        val every = Prefs.settings.value.repairEveryClip
        var repaired = 0
        var failedLineUp = 0
        ClipKeeper.fromObsCopies()
        for (rec in ClipStore.recordings.value) {
            if (!rec.session || rec.clips.isEmpty()) continue
            // the stretches whose line-up failed in this pass: a failure is told once, when it
            // happens, not again on every later pass (they run whenever anything changes)
            val failedNow = mutableListOf<ObsSpan>()
            // 1. line up each stretch of a synced, matching recording, once
            for ((i, sp) in rec.obs.withIndex()) {
                val s = syncs[sp.file] ?: continue
                if (s.state != Sync.SYNCED || !s.trackMatchesLive || sp.alignMs != null || sp.alignFailed) continue
                if (rec.clips.none { it.startMs < sp.toMs && it.endMs > sp.fromMs }) continue
                // no live sound here to line it up with (gone with the app's data): not a failure
                if (ClipStore.audioFor(rec, sp.fromMs, sp.toMs).isEmpty()) continue
                val res = runCatching { lineUp(rec, sp, File(s.localPath)) }.getOrNull()
                if (res == null) failedNow += sp
                ClipStore.update(rec.file) { r ->
                    r.copy(obs = r.obs.mapIndexed { k, o ->
                        if (k == i && o == sp) (if (res != null) o.copy(alignMs = res.alignMs, alignConfidence = res.confidence) else o.copy(alignFailed = true)) else o
                    })
                }
            }
            val now = ClipStore.recordings.value.firstOrNull { it.file == rec.file } ?: continue
            val sources = ClipRepair.sources(now, syncs)
            // 2. each clip: the OBS sound if it qualifies, the live sound if it no longer does
            for (c in now.clips) {
                // where it is in the session is a guess: nothing is put together from it
                if (c.fromOwn) continue
                val inside = now.obs.any { sp -> sp.fromMs < c.endMs && sp.toMs > c.startMs && syncs[sp.file]?.state == Sync.SYNCED && syncs[sp.file]?.trackMatchesLive == true }
                val want = if (c.sourceChosen) c.audioSource == "obs" else ClipRepair.qualifies(c, now, sources, every)
                if (!c.sourceChosen && inside && failedNow.any { it.fromMs < c.endMs && it.toMs > c.startMs } && ClipRepair.choppy(c, now)) failedLineUp++
                val from = (c.startMs - ClipAudio.SPARE_MS).coerceAtLeast(0)
                val to = minOf(c.endMs + ClipAudio.SPARE_MS, maxOf(now.durationMs, c.endMs))
                if (want && sources.isNotEmpty() && !(c.obsCovers(from, to) && File(dir, c.repairedFile).exists())) {
                    val made = render(now, c, from, to, sources) ?: continue
                    // the file's start stands for [from], less the silence the encoder put in front
                    val fileStart = from - startDelayMs
                    ClipStore.update(now.file) { r -> r.copy(clips = r.clips.map {
                        if (it.id == c.id && it.startMs == c.startMs && it.endMs == c.endMs) it.copy(audioSource = "obs", repairedFile = made, repairedFromMs = fileStart,
                            repairedToMs = to, repairedAt = System.currentTimeMillis()) else it
                    }) }
                    if (!c.sourceChosen) repaired++
                } else if (!want && c.audioSource == "obs") {
                    ClipStore.update(now.file) { r -> r.copy(clips = r.clips.map { if (it.id == c.id) it.copy(audioSource = "live") else it }) }
                }
            }
        }
        // repaired sound no clip uses any more (a clip deleted, or trimmed and made again)
        if (ClipStore.loadedOk) Sweeps.repaired(dir, ClipStore.recordings.value, ClipStore.deleted, ClipStore.keep, held.toSet())
        if (repaired > 0) Director.toast(if (repaired == 1) "1 choppy clip replaced with the clean OBS sound." else "$repaired choppy clips replaced with the clean OBS sound.")
        else if (failedLineUp > 0) Director.toast("Couldn't line up the OBS copy with ${if (failedLineUp == 1) "a choppy clip" else "$failedLineUp choppy clips"}, so ${if (failedLineUp == 1) "it keeps" else "they keep"} the live sound.")
    }

    /** Finds how much later the OBS copy is than the live copy, on a gap-free 20 s of [sp]. */
    private suspend fun lineUp(rec: Recording, sp: ObsSpan, synced: File): Align.Result? {
        val len = minOf(ALIGN_WINDOW_MS, sp.toMs - sp.fromMs - 2000)
        if (len < 5000) return null
        // a stretch with no holes in the live copy, from the start of the span on
        var t = sp.fromMs + 1000
        while (t + len <= sp.toMs && rec.sessionGaps.any { it.atMs < t + len && it.atMs + it.lengthMs > t }) t += 2000
        if (t + len > sp.toMs) return null
        val live = liveSound(rec, t, t + len) ?: return null
        val fileAt = sp.fileStartMs + (t - sp.fromMs).toDouble()
        val obs = PcmCodec.decode(synced, fileAt - ALIGN_MARGIN_MS, fileAt + len + ALIGN_MARGIN_MS) ?: return null
        return Align.find(PcmCodec.mono(live), PcmCodec.mono(obs), PcmCodec.RATE, ALIGN_MARGIN_MS)
    }

    /** The live copy's sound for session time [fromMs]..[toMs], from its pieces. */
    private suspend fun liveSound(rec: Recording, fromMs: Long, toMs: Long): ShortArray? {
        val out = ShortArray(((toMs - fromMs) * PcmCodec.RATE / 1000).toInt() * 2)
        val segs = rec.audioSegments().filter { it.endMs > fromMs && it.startMs < toMs }
        if (segs.isEmpty()) return null
        for (sg in segs) {
            val a = maxOf(fromMs, sg.startMs); val b = minOf(toMs, sg.endMs)
            val pcm = PcmCodec.decode(File(ClipStore.sessionsDir, sg.name), (a - sg.startMs).toDouble(), (b - sg.startMs).toDouble()) ?: continue
            System.arraycopy(pcm, 0, out, ((a - fromMs) * PcmCodec.RATE / 1000).toInt() * 2, minOf(pcm.size, out.size - ((a - fromMs) * PcmCodec.RATE / 1000).toInt() * 2))
        }
        return out
    }

    /** Puts [c]'s sound together for [fromMs]..[toMs] and keeps it; returns the file's name. */
    /** The encoder's start delay found by the last [render], in ms (0 if it couldn't be told). */
    private var startDelayMs = 0L

    private fun measureDelay(pcm: ShortArray, encoded: File): Long {
        val probe = minOf(pcm.size / 2, PcmCodec.RATE * 2)
        if (probe <= 0) return 0
        val ref = PcmCodec.mono(pcm.copyOfRange(0, probe * 2))
        val back = PcmCodec.decode(encoded, 0.0, probe * 1000.0 / PcmCodec.RATE + 200) ?: return 0
        val frames = Align.startDelay(ref, PcmCodec.mono(back), PcmCodec.RATE / 5) ?: return 0
        return Math.round(frames * 1000.0 / PcmCodec.RATE)
    }

    private suspend fun render(rec: Recording, c: Clip, fromMs: Long, toMs: Long, sources: List<ClipRepair.Source>): String? {
        val parts = ClipRepair.plan(fromMs, toMs, sources)
        if (parts.none { it.obs }) return null
        val frames = ((toMs - fromMs) * PcmCodec.RATE / 1000).toInt()
        val name = "${c.id}-${System.currentTimeMillis()}.m4a"
        val tmp = File(dir, "$name.part")
        val enc = PcmCodec.Encoder.open(tmp) ?: return null
        // 10 s at a time, decoded, joined and encoded, so a long clip is never in memory whole
        // (it was, several times over, and a long one could take the app near its memory limit)
        val chunk = ShortArray(CHUNK_FRAMES * 2)
        val loudness = ArrayList<Float>()
        var head = ShortArray(0)
        var ok = true
        var cs = 0
        chunks@ while (cs < frames) {
            val n = minOf(CHUNK_FRAMES, frames - cs)
            java.util.Arrays.fill(chunk, 0, n * 2, 0)
            for ((k, p) in parts.withIndex()) {
                // each part after the first starts 5 ms early, and fades in over the end of the one before
                val pre = if (k == 0) 0 else CROSSFADE_FRAMES
                val at = ((p.fromMs - fromMs) * PcmCodec.RATE / 1000).toInt() - pre
                val end = ((p.toMs - fromMs) * PcmCodec.RATE / 1000).toInt()
                val a = maxOf(at, cs); val b = minOf(end, cs + n)
                if (a >= b) continue
                // every edge here falls on a whole millisecond (48 frames), so these are exact
                val aMs = fromMs + a * 1000L / PcmCodec.RATE
                val bMs = fromMs + b * 1000L / PcmCodec.RATE
                val pcm = if (p.obs) PcmCodec.decode(File(p.obsPath!!), p.fileMs + (aMs - p.fromMs), p.fileMs + (bMs - p.fromMs))
                    else liveSound(rec, aMs, bMs) ?: ShortArray((b - a) * 2)
                if (pcm == null) { ok = false; break@chunks }
                for (f in 0 until minOf(b - a, pcm.size / 2)) {
                    val dst = a + f - cs
                    val g = a + f - at // frame within the part
                    if (g < pre) {
                        val w = g.toFloat() / pre
                        for (ch in 0..1) chunk[dst * 2 + ch] = (chunk[dst * 2 + ch] * (1 - w) + pcm[f * 2 + ch] * w).toInt().coerceIn(-32768, 32767).toShort()
                    } else {
                        chunk[dst * 2] = pcm[f * 2]; chunk[dst * 2 + 1] = pcm[f * 2 + 1]
                    }
                }
            }
            if (cs == 0) head = chunk.copyOfRange(0, minOf(n, PcmCodec.RATE * 2) * 2)
            loudness += envelope(chunk, n)
            if (!enc.write(chunk, n * 2)) { ok = false; break }
            cs += n
        }
        if (!enc.finish() || !ok) { tmp.delete(); return null }
        // the encoder adds a little silence at the start (it differs between phones): measure it
        // on the first two seconds, so the clip's sound lands exactly where it was
        startDelayMs = measureDelay(head, tmp)
        if (!tmp.renameTo(File(dir, name))) { tmp.delete(); return null }
        SafeWrite.sync(File(dir, name))
        AppLog.i("repair", "Clip ${c.id} has the clean OBS sound now (${(toMs - fromMs) / 1000} s put together).")
        // its loudness, one value per 100 ms like the session's, for the trimmer's waveform
        runCatching { File(dir, "$name.env").writeText(loudness.joinToString(",") { "%.3f".format(java.util.Locale.US, it) }) }
        return name
    }

    /** One loudness value per 100 ms of the first [frames] frames of [pcm] (a whole 100 ms only). */
    private fun envelope(pcm: ShortArray, frames: Int): List<Float> {
        val step = PcmCodec.RATE / 10
        return (0 until frames / step).map { w ->
            var peak = 0
            for (f in w * step until (w + 1) * step) peak = maxOf(peak, kotlin.math.abs(pcm[f * 2].toInt()), kotlin.math.abs(pcm[f * 2 + 1].toInt()))
            kotlin.math.sqrt(peak / 32768f)
        }
    }

    /**
     * The session's waveform with clip [c]'s stretch taken from its OBS sound when it has one,
     * so the trimmer shows what will be heard.
     */
    fun envelopeFor(c: Clip, session: List<Float>): List<Float> {
        if (c.audioSource != "obs" || c.repairedFile.isEmpty()) return session
        val env = runCatching { File(dir, "${c.repairedFile}.env").readText().split(',').map { it.toFloat() } }.getOrNull() ?: return session
        val out = session.toMutableList()
        val first = (c.repairedFromMs / 100).toInt()
        for ((j, v) in env.withIndex()) if (first + j in out.indices) out[first + j] = v
        return out
    }
}
