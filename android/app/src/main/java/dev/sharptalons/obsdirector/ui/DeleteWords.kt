package dev.sharptalons.obsdirector.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.StudioProjects
import dev.sharptalons.obsdirector.core.named
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * Deleting a clip that has Clip Studio projects asks about them too. A project can only be opened from its clip, and the
 * app clears away those of deleted clips when it next starts (so Undo still finds them); videos exported from them are
 * files of their own and stay.
 */

/**
 * The names of the projects that go when [clips] ("recording file" to "clip id") are deleted. A project made of a booth
 * clip is its recording's, so it goes only with a whole recording of [wholeRecordings].
 */
internal fun projectsGoing(all: Collection<StudioProject>, clips: List<Pair<String, String>>, wholeRecordings: Set<String> = emptySet()): List<String> {
    val ids = clips.map { it.second }.toSet()
    val going = all.filter { p ->
        val bits = p.key.split('|')
        val id = bits.getOrElse(1) { "" }
        p.holdsWork && (id in ids || id.startsWith("booth-") && bits[0] in wholeRecordings)
    }.sortedByDescending { maxOf(it.updatedAt, it.createdAt) }
    return named(going).map { it.name }
}

internal data class DeleteQuestion(val title: String, val body: String)

/** What to ask when deleting [what] ("this clip", "3 clips") takes the projects [names] with it; null when it takes none. */
internal fun projectsQuestion(what: String, many: Boolean, names: List<String>): DeleteQuestion? {
    if (names.isEmpty()) return null
    val n = names.size
    val said = when {
        n > 3 -> names.take(3).joinToString(", ") + " and ${n - 3} more"
        n == 1 -> names[0]
        else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
    }
    val goes = if (n == 1) "It goes" else "They go"
    return DeleteQuestion("Delete $what and ${if (many) "their" else "its"} $n Clip Studio ${if (n == 1) "project" else "projects"}?",
        "$said. $goes with the ${what.substringAfterLast(' ')} and can't be opened after. Videos already exported stay.")
}

/**
 * [ConfirmDelete] for clips: as given where none of them has a Clip Studio project; else it names the projects first, and
 * its keys are Delete and Keep.
 */
@Composable
internal fun ConfirmDeleteClips(what: String, clips: List<Pair<String, String>>, title: String, body: String, confirmLabel: String,
                                onConfirm: () -> Unit, onDone: () -> Unit, wholeRecordings: Set<String> = emptySet()) {
    // read from the phone first, so the question never changes under the finger
    val names by produceState<List<String>?>(null, clips) {
        value = withContext(Dispatchers.IO) { projectsGoing(StudioProjects.all(), clips, wholeRecordings) }
    }
    val found = names ?: return
    val q = projectsQuestion(what, what.endsWith("clips"), found)
    if (q == null) ConfirmDelete(title, body, confirmLabel, onConfirm, onDone)
    else ConfirmDelete(q.title, q.body + "\n\n" + body, "Delete", onConfirm, onDone, dismissLabel = "Keep")
}
