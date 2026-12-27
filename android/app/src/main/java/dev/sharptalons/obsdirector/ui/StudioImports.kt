package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.StudioEditor
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.StudioProjects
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

    /** Copies something in with [get] (null: it failed, and said so) and puts it into [ed]'s project with [put]. */
    fun <T : Any> bring(ed: StudioEditor, get: suspend () -> T?, put: StudioProject.(T) -> StudioProject, then: (T) -> Unit = {}) {
        val key = ed.project.key
        coming[key] = (coming[key] ?: 0) + 1
        scope.launch {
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
        val kept = StudioProjects.load(key) ?: left[key] ?: return
        val next = kept.change()
        if (next == kept) return
        val done = next.copy(dirty = true, updatedAt = System.currentTimeMillis())
        left[key]?.let { left[key] = done }
        StudioProjects.save(done)
    }

    /** [made] was exported: its project has nothing unexported, unless it was changed since. */
    fun exported(made: StudioProject) {
        val live = open[made.key]
        val now = live?.project ?: StudioProjects.load(made.key) ?: return
        fun work(p: StudioProject) = p.copy(playheadMs = 0, tab = "", timelineZoom = 0f, fileName = "", name = "", draft = null, dirty = false, updatedAt = 0)
        if (work(now) != work(made)) return
        if (live != null) { live.markClean(); keepStudio(live.project) } else StudioProjects.save(now.copy(dirty = false))
    }

    /** [p] replaced the phone's video, as it is now: kept so, also in an editor opened on it meanwhile. */
    fun replaced(p: StudioProject) {
        val live = open[p.key]
        if (live == null) { if (p.key !in deleted) StudioProjects.save(p); return }
        live.edit { copy(parts = p.parts, words = p.words, photos = p.photos) }
        live.markClean()
        StudioProjects.save(live.project)
    }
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
