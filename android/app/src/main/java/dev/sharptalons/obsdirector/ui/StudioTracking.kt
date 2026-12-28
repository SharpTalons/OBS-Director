package dev.sharptalons.obsdirector.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.sharptalons.obsdirector.core.AppLog
import dev.sharptalons.obsdirector.core.FollowTap
import dev.sharptalons.obsdirector.core.SubjectFinder
import dev.sharptalons.obsdirector.core.SubjectPlan
import dev.sharptalons.obsdirector.core.VideoEdit
import dev.sharptalons.obsdirector.core.VideoPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val NOBODY = "No person found in this video. The middle is shown."
internal const val NOTHING_TO_FOLLOW = "The whole picture shows, so there is nothing to follow. Choose another shape, or Fill."
internal const val CANT_TRACK = "Subject tracking can't run on this phone."
internal const val LOOK_FAILED = "Subject tracking couldn't look through this video. The middle is shown."
internal const val EXPORT_OFF = "Export stopped. Track subject was turned off."
internal const val EXPORT_CHANGED = "Export stopped. The video's parts changed."

/** What finds the people; [SubjectFinder] in the app. */
internal interface PeopleFinder {
    val available: Boolean
    fun size(path: String): Pair<Int, Int>
    suspend fun kept(context: Context, path: String): SubjectFinder.Found
    suspend fun find(context: Context, path: String, need: List<LongRange>, progress: (Float) -> Unit, partial: (SubjectFinder.Found) -> Unit): SubjectFinder.Found
    /** Looks through [need] again for the person chosen by [tap]; null where there is no such second look. */
    suspend fun again(context: Context, path: String, need: List<LongRange>, tap: FollowTap, progress: (Float) -> Unit, partial: (SubjectFinder.Found) -> Unit): SubjectFinder.Found? = null
}

internal object OnPhoneFinder : PeopleFinder {
    override val available get() = SubjectFinder.available
    override fun size(path: String) = VideoEdit.sizeOf(path, false)
    override suspend fun kept(context: Context, path: String) = SubjectFinder.kept(context, path)
    override suspend fun find(context: Context, path: String, need: List<LongRange>, progress: (Float) -> Unit, partial: (SubjectFinder.Found) -> Unit) =
        SubjectFinder.find(context, path, need, progress, partial)
    override suspend fun again(context: Context, path: String, need: List<LongRange>, tap: FollowTap, progress: (Float) -> Unit, partial: (SubjectFinder.Found) -> Unit) =
        SubjectFinder.again(context, path, need, tap, progress, partial)
}

/** The finder studios use (pictures and checks can stand one in, as the detector runs only on a phone). */
internal var studioFinder: PeopleFinder = OnPhoneFinder

/**
 * The looking through a studio's videos while it is open, on [scope] (the screen's: leaving stops it, and what was looked
 * through is kept). [known] fills as it goes, so the crop follows as far as it knows.
 */
internal class StudioTracking(private val context: Context, private val scope: CoroutineScope, val finder: PeopleFinder = studioFinder) {
    var known by mutableStateOf(mapOf<String, SubjectPlan.Known>())
        private set
    /** how far the looking is, 0..100; null when none is going on */
    var progress by mutableStateOf<Int?>(null)
        private set
    private var job: Job? = null
    private var wanted: Map<String, List<LongRange>> = emptyMap()
    /** the chosen people: those asked for, and those the stretches have been looked through for */
    private var chosen: List<FollowTap> = emptyList()
    private var looked: Set<Pair<FollowTap, List<LongRange>>> = emptySet()
    private var failed = false
    /** counts the findings: only the latest writes what it finds and how far it is */
    private var run = 0
    private val tracks = HashMap<Triple<String, Double, List<FollowTap>>, Pair<SubjectPlan.Known, SubjectPlan.Track>>()

    /** The crop's path for the file [path], from what is known so far; null when nothing is. */
    fun track(path: String, canvas: Double, follows: List<FollowTap>): SubjectPlan.Track? {
        val k = known[path] ?: return null
        val mine = follows.filter { it.path == path }
        val key = Triple(path, canvas, mine)
        tracks[key]?.let { if (it.first === k) return it.second }
        return SubjectPlan.track(k, canvas, mine).also { tracks[key] = k to it }
    }

    /**
     * Looks through what the [parts] use and isn't known yet, and then again for each person chosen by a tap ([follows]),
     * from that part on. [off] is told why when that can't be done, or when there is nobody to follow at all.
     */
    fun find(parts: List<VideoPart>, follows: List<FollowTap> = emptyList(), off: (String) -> Unit) {
        val need = SubjectPlan.needs(parts)
        // each chosen person with the stretches they are wanted in
        val rounds = follows.mapNotNull { f ->
            val there = need[f.path].orEmpty().mapNotNull { r -> (maxOf(r.first, f.fromMs)..r.last).takeIf { it.first < it.last } }
            if (there.isEmpty()) null else f to there
        }
        if (job?.isActive == true && need == wanted && follows == chosen) return
        if (job?.isActive != true && SubjectPlan.ready(parts, known) && looked.containsAll(rounds)) { failed = false; if (!SubjectPlan.anyone(parts, known)) off(NOBODY); return }
        val mine = ++run
        job?.cancel()
        wanted = need
        chosen = follows
        failed = false
        job = scope.launch {
            try {
                val all = need.values.sumOf { r -> r.sumOf { it.last - it.first } }.coerceAtLeast(1)
                var before = 0L
                for ((path, ranges) in need) {
                    val (w, h) = withContext(Dispatchers.IO) { finder.size(path) }
                    fun take(f: SubjectFinder.Found) { if (mine == run) known = known + (path to SubjectPlan.Known(w, h, f.looks, f.covered)) }
                    val kept = finder.kept(context, path)
                    take(kept)
                    val share = ranges.sumOf { it.last - it.first }
                    if (SubjectFinder.missing(ranges, kept.covered).isNotEmpty()) {
                        if (!finder.available) { failed = true; off(CANT_TRACK); return@launch }
                        progress = (before * 100 / all).toInt()
                        // handed over as children of this job: it isn't done until they have landed, so [ready] sees them
                        take(finder.find(context, path, ranges, { done -> this@launch.launch { if (mine == run && progress != null) progress = ((before + share * done) * 100 / all).toInt().coerceIn(0, 100) } },
                            { f -> this@launch.launch { take(f) } }))
                    }
                    before += share
                }
                for (round in rounds) {
                    val (tap, there) = round
                    val k = known[tap.path] ?: continue
                    if (round in looked || !finder.available) continue
                    progress = 0
                    finder.again(context, tap.path, there, tap, { done -> this@launch.launch { if (mine == run && progress != null) progress = (done * 100).toInt().coerceIn(0, 100) } },
                        { f -> this@launch.launch { if (mine == run) known = known + (tap.path to SubjectPlan.Known(k.w, k.h, f.looks, f.covered)) } })
                        ?.let { f -> if (mine == run) known = known + (tap.path to SubjectPlan.Known(k.w, k.h, f.looks, f.covered)) }
                    looked = looked + round
                }
                if (!SubjectPlan.anyone(parts, known)) off(NOBODY)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // (also out of memory, or the detector's code not loading: the app goes on without tracking)
                AppLog.w("studio", "Looking for people failed: $e")
                failed = true
                off(LOOK_FAILED)
            } finally {
                if (mine == run) progress = null
            }
        }
    }

    fun stop() {
        run++
        job?.cancel()
        job = null
        progress = null
    }

    /** Waits until everything the [parts] use is looked through, for a video to be made; false when it can't be, or was stopped. */
    suspend fun ready(parts: List<VideoPart>, follows: List<FollowTap> = emptyList(), off: (String) -> Unit): Boolean {
        find(parts, follows, off)
        job?.join()
        return !failed && SubjectPlan.ready(parts, known)
    }

    /**
     * What to say when [ready] gave false and the person didn't stop the export itself; [on]: Track subject still is. Null
     * when why has been said already.
     */
    fun stoppedWhy(on: Boolean): String? = if (failed) null else if (!on) EXPORT_OFF else EXPORT_CHANGED
}
