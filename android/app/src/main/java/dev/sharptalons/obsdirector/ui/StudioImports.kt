package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.StudioEditor
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.StudioProjects
import dev.sharptalons.obsdirector.core.movedFollows
import dev.sharptalons.obsdirector.core.repointed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * What is still on its way into a project when Clip Studio is left: photos and songs being copied in, a video being put in
 * place. It goes on, and lands in that project: in its editor when it is open (also opened again meanwhile), else in what is
 * kept. All on the main thread.
 */
internal object StudioImports {
    /** where the copying runs: not the screen's, which ends with it */
    var scope: CoroutineScope = MainScope()
    private val open = HashMap<String, StudioEditor>()
    private val coming = HashMap<String, Int>()
    /** a project as it was left with something still on its way (a new one may not be on the phone yet) */
    private val left = HashMap<String, StudioProject>()
    private val deleted = HashSet<String>()

    fun opened(ed: StudioEditor) { open[ed.project.key] = ed; deleted -= ed.project.key }

    fun closed(ed: StudioEditor) {
        val key = ed.project.key
        if (open[key] !== ed) return
        open -= key
        if (key in coming) left[key] = ed.project
    }

    /** The project was deleted: nothing lands in it any more. */
    fun forget(key: String) { deleted += key; left -= key }

    /** Copies something in with [get] (null: it failed, and said so) and puts it into [ed]'s project with [put]; its job, to cancel. */
    fun <T : Any> bring(ed: StudioEditor, get: suspend () -> T?, put: StudioProject.(T) -> StudioProject, then: (T) -> Unit = {}): kotlinx.coroutines.Job {
        val key = ed.project.key
        coming[key] = (coming[key] ?: 0) + 1
        return scope.launch {
            try {
                val got = get() ?: return@launch
                land(key) { put(got) }
                then(got)
            } finally {
                val n = (coming[key] ?: 1) - 1
                if (n <= 0) { coming -= key; left -= key } else coming[key] = n
            }
        }
    }

    /** [change] to the project under [key], wherever it is now: one step, saved. */
    fun land(key: String, change: StudioProject.() -> StudioProject) {
        val live = open[key]
        if (live != null) { live.edit(change); keepStudio(live.project); return }
        if (key in deleted) return
        fun landed(p: StudioProject): StudioProject {
            val next = p.change()
            return if (next == p) p else next.copy(dirty = true, updatedAt = System.currentTimeMillis())
        }
        // (as it is kept now; a new one left before it was kept, as it was left)
        val done = StudioProjects.change(key, ::landed) ?: left[key]?.let { p -> landed(p).also { if (it != p) StudioProjects.save(it) } } ?: return
        if (key in left) left[key] = done
    }

    /** [made] was exported: its project has nothing unexported, unless it was changed since. */
    fun exported(made: StudioProject) {
        fun same(p: StudioProject) = work(p.copy(draft = made.draft)) == work(made)
        val live = open[made.key]
        if (live == null) StudioProjects.change(made.key) { if (same(this)) copy(dirty = false) else this }
        else if (same(live.project)) { live.markClean(); keepStudio(live.project) }
    }

    /**
     * The phone's video (at [from], its plain copy kept at [to]) was replaced with [made], asked for when the project was
     * [pressed]. Unchanged since, it is kept as what was made, with nothing unexported: true. Changed meanwhile, what was
     * done stays, only its parts move to the plain copy, and it is still not exported: false. In the editor when one is
     * open on it (also opened again meanwhile), else in what is kept.
     */
    fun replaced(pressed: StudioProject, made: StudioProject, from: String, to: String): Boolean {
        val key = pressed.key
        val live = open[key]
        live?.commit()
        var unchanged = true
        fun after(p: StudioProject): StudioProject {
            unchanged = work(p) == work(pressed)
            return if (unchanged) repointed(p, from, to).copy(parts = made.parts, words = made.words, photos = made.photos, follows = movedFollows(p.follows, from, to))
            else repointed(p, from, to)
        }
        if (live != null) {
            val next = after(live.project)
            live.edit { next }
            if (unchanged) live.markClean()
            StudioProjects.save(live.project)
        } else if (key !in deleted) {
            val kept = StudioProjects.change(key) { after(this).let { if (unchanged) it.copy(dirty = false) else it } }
            if (kept == null) StudioProjects.save(made.copy(dirty = false, follows = movedFollows(made.follows, from, to)))
        }
        return unchanged
    }

    /** What of [p] is the person's work: not where they were in it, nor its name. */
    private fun work(p: StudioProject) = p.copy(playheadMs = 0, tab = "", timelineZoom = 0f, fileName = "", name = "", dirty = false, updatedAt = 0)
}

/**
 * The studio is left, however it is left: a gesture under way ends as it is, and the project is kept with where it was.
 */
internal fun leaveStudio(ed: StudioEditor, ui: StudioUi) {
    ed.commit()
    ed.setPlayhead(ui.t)
    ed.setView(ui.tab.name, ui.pxPerMs)
    keepStudio(ed.project)
}

/** What the word box holds that isn't in the project yet: null when nothing of the person's would be lost. */
internal fun wordDraft(p: StudioProject, typed: dev.sharptalons.obsdirector.core.WordBlock): dev.sharptalons.obsdirector.core.WordBlock? {
    val had = p.words.firstOrNull { it.id == typed.id }
    return when {
        had == typed -> null
        had == null && typed.text.isBlank() && typed.line2.isBlank() -> null
        else -> typed
    }
}
