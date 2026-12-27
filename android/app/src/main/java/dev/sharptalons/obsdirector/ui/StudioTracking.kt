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

/** What finds the people; [SubjectFinder] in the app. */
internal interface PeopleFinder {
    val available: Boolean
    fun size(path: String): Pair<Int, Int>
    suspend fun kept(context: Context, path: String): SubjectFinder.Found
    suspend fun find(context: Context, path: String, need: List<LongRange>, progress: (Float) -> Unit, partial: (SubjectFinder.Found) -> Unit): SubjectFinder.Found
}

internal object OnPhoneFinder : PeopleFinder {
    override val available get() = SubjectFinder.available
    override fun size(path: String) = VideoEdit.sizeOf(path, false)
    override suspend fun kept(context: Context, path: String) = SubjectFinder.kept(context, path)
    override suspend fun find(context: Context, path: String, need: List<LongRange>, progress: (Float) -> Unit, partial: (SubjectFinder.Found) -> Unit) =
        SubjectFinder.find(context, path, need, progress, partial)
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
    private var failed = false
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
     * Looks through what the [parts] use and isn't known yet. [off] is told why when that can't be done, or when there is
     * nobody to follow at all.
     */
    fun find(parts: List<VideoPart>, off: (String) -> Unit) {
        val need = SubjectPlan.needs(parts)
        if (job?.isActive == true && need == wanted) return
        if (job?.isActive != true && SubjectPlan.ready(parts, known)) { if (!SubjectPlan.anyone(parts, known)) off(NOBODY); return }
        job?.cancel()
        wanted = need
        failed = false
        job = scope.launch {
            try {
                val all = need.values.sumOf { r -> r.sumOf { it.last - it.first } }.coerceAtLeast(1)
                var before = 0L
                for ((path, ranges) in need) {
                    val (w, h) = withContext(Dispatchers.IO) { finder.size(path) }
                    fun take(f: SubjectFinder.Found) { known = known + (path to SubjectPlan.Known(w, h, f.looks, f.covered)) }
                    val kept = finder.kept(context, path)
                    take(kept)
                    val share = ranges.sumOf { it.last - it.first }
                    if (SubjectFinder.missing(ranges, kept.covered).isNotEmpty()) {
                        if (!finder.available) { failed = true; off(CANT_TRACK); return@launch }
                        progress = (before * 100 / all).toInt()
                        take(finder.find(context, path, ranges, { done -> scope.launch { if (progress != null) progress = ((before + share * done) * 100 / all).toInt().coerceIn(0, 100) } },
                            { f -> scope.launch { take(f) } }))
                    }
                    before += share
                }
                if (!SubjectPlan.anyone(parts, known)) off(NOBODY)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.w("studio", "Looking for people failed: ${e.message}")
                failed = true
                off(LOOK_FAILED)
            } finally {
                progress = null
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        progress = null
    }

    /** Waits until everything the [parts] use is looked through, for a video to be made; false when it can't be, or was stopped. */
    suspend fun ready(parts: List<VideoPart>, off: (String) -> Unit): Boolean {
        find(parts, off)
        job?.join()
        return !failed && SubjectPlan.ready(parts, known)
    }
}
