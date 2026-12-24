package dev.sharptalons.obsdirector.ui

/*
 * The plain decisions behind Edit note, Desk and the small boxes, with no Compose in them so each is tested on its own
 * (BoxLogicTest): how runs of marked clips fold in the chat, which colour a name keeps, the order of the tags while the
 * note sheet is open, the next clip without a note, whether a typed address can be a PC, and whether a download fits.
 */

// ------------------------------------------------------------------------------------------------ Desk

/** A row of the chat after folding: one thing as it is, or a run of marked clips shown as "4 clips marked · Show". */
internal sealed class Folded<T> {
    class One<T>(val item: T) : Folded<T>()
    /** [hidden] are the older clips of the run, oldest first; the newest of the run follows as a [One]. [key] names the run. */
    class Run<T>(val key: String, val count: Int, val hidden: List<T>) : Folded<T>()
}

/**
 * Folds each run of two or more marked clips next to each other (oldest first) into one line, the newest of the run
 * staying shown under it. Runs whose key is in [open] stay unfolded. Anything else breaks a run.
 */
internal fun <T> foldMarks(items: List<T>, isMark: (T) -> Boolean, key: (T) -> String, open: Set<String> = emptySet()): List<Folded<T>> {
    val out = mutableListOf<Folded<T>>()
    var i = 0
    while (i < items.size) {
        if (!isMark(items[i])) { out += Folded.One(items[i]); i++; continue }
        var j = i
        while (j < items.size && isMark(items[j])) j++
        val run = items.subList(i, j)
        val runKey = key(run.first())
        if (run.size >= 2 && runKey !in open) { out += Folded.Run(runKey, run.size, run.dropLast(1)); out += Folded.One(run.last()) }
        else run.forEach { out += Folded.One(it) }
        i = j
    }
    return out
}

/** How many name colours there are; a name keeps its one colour everywhere, whatever its capitals or spaces. */
internal const val NAME_INKS = 7

internal fun nameInkIndex(name: String): Int = (name.trim().lowercase().hashCode() and 0x7fffffff) % NAME_INKS

/** "Ama's phone" → "A"; a blank name → "?". */
internal fun initialOf(name: String): String = name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"

/** An alert card's link to Stream and PC: the group it is about, or null when the page has nothing on it. From the card's id, "alert-drops-…". */
internal fun alertGroup(messageId: String): String? = when (messageId.removePrefix("alert-").substringBefore('-')) {
    "drops" -> "stream"
    "disk" -> "pc"
    else -> null
}

// ------------------------------------------------------------------------------------------------ Edit note

/** The tags in the order the note sheet shows them, worked out once as it opens: the clip's own first, then the rest. */
internal fun tagOrder(chosen: List<String>, all: List<String>): List<String> =
    distinctTags(chosen + all.filterNot { hasTag(chosen, it) })

/** A new tag goes at the end of the group, where "+ New tag" was typed in; one already there keeps its place (and its spelling). */
internal fun withNewTag(order: List<String>, typed: String): Pair<List<String>, String>? {
    val t = typed.trim().take(24)
    if (t.isEmpty()) return null
    val had = order.firstOrNull { tagLabel(it).equals(t, ignoreCase = true) }
    return if (had != null) order to had else (order + t) to t
}

/**
 * The next clip of the session without a note, after [currentId] in list order and then from the start: so a whole
 * service is named in one go. [noted] are clips noted while the sheet was open (their saved note may not be in yet).
 */
internal fun <T> nextWithoutNote(clips: List<T>, currentId: String, id: (T) -> String, note: (T) -> String, noted: Set<String> = emptySet()): T? {
    val at = clips.indexOfFirst { id(it) == currentId }
    val order = if (at < 0) clips else clips.drop(at + 1) + clips.take(at)
    return order.firstOrNull { id(it) != currentId && id(it) !in noted && note(it).isBlank() }
}

/** "2 of 4": where the clip stands in its session, or null when it's alone or not found. */
internal fun <T> placeIn(clips: List<T>, currentId: String, id: (T) -> String): String? {
    val at = clips.indexOfFirst { id(it) == currentId }
    return if (at < 0 || clips.size < 2) null else "${at + 1} of ${clips.size}"
}

/** Whether the sheet holds changes worth asking about: a note or tags changed, or a tag typed and not yet added. */
internal fun noteChanged(note0: String, tags0: List<String>, note: String, tags: List<String>, typedTag: String): Boolean =
    note.trim() != note0.trim() || tags.map { tagLabel(it).lowercase() }.toSet() != tags0.map { tagLabel(it).lowercase() }.toSet() ||
        (typedTag.isNotBlank() && !hasTag(tags, typedTag.trim()))

/** What Save keeps: the tags, plus one typed and not added yet. */
internal fun tagsToSave(tags: List<String>, typedTag: String): List<String> {
    val t = typedTag.trim().take(24)
    return if (t.isNotEmpty() && !hasTag(tags, t)) tags + t else tags
}

// ------------------------------------------------------------------------------------------------ Connect, Download

private val ipPattern = Regex("^(25[0-5]|2[0-4]\\d|1?\\d?\\d)(\\.(25[0-5]|2[0-4]\\d|1?\\d?\\d)){3}$")

/** Today's check of a typed PC address: null when it can be one, else what to tell the person. */
internal fun addressProblem(ip: String): String? = when {
    ip.isBlank() -> "Type the PC's address first. It's four numbers with dots, like 192.168.1.24."
    !ipPattern.matches(ip.trim()) -> "That doesn't look like an address. It's four numbers with dots, like 192.168.1.24."
    else -> null
}

/** What a phone keeps free after a download, so it never fills up completely (the level Monitor calls almost full). */
internal const val ROOM_KEPT = 300L shl 20

/** Whether a download of about [bytes] fits on the phone; an unknown size of storage ([totalBytes] 0) never stops it. */
internal fun enoughRoom(bytes: Long, freeBytes: Long, totalBytes: Long): Boolean = totalBytes <= 0 || freeBytes - bytes >= ROOM_KEPT

/** What leaving the connected PC would end, line by line, or null when nothing would (then no question is asked). */
internal fun leaveWarning(runningClip: String?, recordingHere: Boolean): List<String>? = listOfNotNull(
    runningClip?.let { "$it, running now, ends and is saved." },
    if (recordingHere) "This phone stops keeping the session's sound and clips from OBS's recording." else null,
).ifEmpty { null }

/** The PC's words with its PIN question are shown only when they say more than "Booth PIN" does (any line about the PIN doesn't). */
internal fun pinWordsAddSomething(message: String): Boolean = message.isNotBlank() && !message.contains("PIN", ignoreCase = true)
