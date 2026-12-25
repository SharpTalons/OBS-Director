package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.net.data
import dev.sharptalons.obsdirector.net.ok
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What the PC answered to putting the controller's clips on its booth list. */
sealed interface BoothAnswer {
    /** an older PC side: there is no booth list at all */
    data object NoBooth : BoothAnswer
    data class Official(val clips: List<Clip>) : BoothAnswer
    data class Failed(val error: String) : BoothAnswer
}

/** [res] is list.sync's answer (null: it never went); [official] reads the official clips from its data. */
fun boothAnswer(res: JsonObject?, official: (JsonObject) -> List<Clip>?): BoothAnswer {
    if (res == null) return BoothAnswer.Failed("not_connected")
    if (!res.ok()) {
        return BoothAnswer.Failed(res["error"]?.jsonPrimitive?.content ?: "failed")
    }
    return res.data()?.let(official)?.let { BoothAnswer.Official(it) } ?: BoothAnswer.Failed("failed")
}

/** The PC, as far as the files beside a recording need it. */
interface ListPc {
    suspend fun sync(file: String, clips: List<Clip>): BoothAnswer
    /** null when the PC has the files, else why not */
    suspend fun write(file: String, view: List<Clip>): String?
    /** what else the files are made from (the picture's frame rate) */
    fun stamp(file: String): Any? = null
    /** still connected, and its welcome has come */
    fun linked(): Boolean = true
}

/** Why a send didn't go; [booth]: the booth list couldn't be got, so nothing was written and it is to be tried again. */
data class ListSent(val error: String?, val booth: Boolean = false)

/**
 * The files beside each recording (.edl, .csv …): one writer at a time for each, and each takes what it writes when its turn
 * comes. [had]: whether a list with clips in it was written there before; [keep] remembers that.
 */
class ClipFiles(private val pc: ListPc, private val had: (String) -> Boolean, private val keep: (String, Boolean) -> Unit) {
    private val turns = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    /** the official list last written to each recording, so only a change to it is written again */
    private val written = java.util.concurrent.ConcurrentHashMap<String, Pair<Map<String, String>, Any?>>()

    /** A new connection: what was written says nothing now. */
    fun forgetWritten() = written.clear()

    /** [block] after whoever is writing [file]'s files now. */
    suspend fun <T> inTurn(file: String, block: suspend () -> T): T = turns.getOrPut(file) { Mutex() }.withLock { block() }

    /** The controller's own list: onto the booth list, then the official one into the files. [clips] null: nothing to send. */
    suspend fun send(file: String, clips: () -> List<Clip>?): ListSent = inTurn(file) {
        val own = clips() ?: return@inTurn ListSent(null)
        val answer = pc.sync(file, own)
        if (answer is BoothAnswer.Failed) return@inTurn ListSent(answer.error, booth = true)
        // lost on the way here: what was answered may not be about this connection
        if (!pc.linked()) return@inTurn ListSent("disconnected", booth = true)
        val view = (answer as? BoothAnswer.Official)?.clips ?: own
        // taken before the write: a picture that arrives during it isn't in the files
        val want = ClipLists.signatures(view) to pc.stamp(file)
        val error = put(file, view)
        if (error == null && answer is BoothAnswer.Official) written[file] = want
        ListSent(error)
    }

    /** The booth's own change: the official list into the files. [view] null: not to be written now. */
    suspend fun official(file: String, view: () -> List<Clip>?) = inTurn(file) {
        val now = view() ?: return@inTurn
        val want = ClipLists.signatures(now) to pc.stamp(file)
        // an empty list only replaces one that had clips
        if (written[file] == want || now.isEmpty() && !had(file) && written[file]?.first.isNullOrEmpty()) return@inTurn
        if (put(file, now) == null) written[file] = want
    }

    private suspend fun put(file: String, view: List<Clip>): String? {
        val error = pc.write(file, view)
        if (error == null) keep(file, view.isNotEmpty()) else written.remove(file)
        return error
    }
}

/** The recordings whose files were last written with clips in them, kept in [store]. */
class WrittenLists(private val store: () -> java.io.File) {
    private val files by lazy {
        runCatching { Json.decodeFromString<List<String>>(store().readText()).toHashSet() }.getOrDefault(HashSet())
    }

    @Synchronized
    operator fun contains(file: String) = file in files

    /** Changed and saved in one step, and the saved file replaced whole. */
    @Synchronized
    fun set(file: String, any: Boolean) {
        if (!(if (any) files.add(file) else files.remove(file))) return
        runCatching {
            val to = store()
            val part = java.io.File(to.path + ".part")
            part.writeText(Json.encodeToString(files.toList()))
            java.nio.file.Files.move(part.toPath(), to.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

/** Where clip [clipId] begins in recording [file]: by this phone's own clip, else by the booth list; null if neither has it. */
fun clipStartIn(recs: List<Recording>, listed: List<BoothClip>?, file: String, clipId: String): Long? =
    ClipLists.of(recs, file).firstOrNull { it.id == clipId }?.startMs ?: listed?.firstOrNull { it.id == clipId }?.fromMs
