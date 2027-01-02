package dev.sharptalons.obsdirector.core

import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/**
 * Translates the second captions, on the captions thread ([CaptionMaker]'s), so the listener and the translator are never
 * in memory together. A language the person has just added, or "Translate again", is held back only by what holds
 * captions asked for ([captionHold]); what only follows a change of the first language's words also waits politely, as
 * captions done by themselves do. The translator is loaded, does what is waiting and goes. What waits is worked out from
 * the captions themselves, so it is there again after the app was closed.
 */
object Translator {
    /** A clip's second language that isn't done: being translated, or why it isn't. */
    data class Status(val working: Boolean = false, val why: String? = null, val percent: Int? = null,
                      /** its language was deleted meanwhile: forgotten once it is on the phone again */
                      val gone: Boolean = false)

    /** why a translation isn't done, in the words every page says. The first two wait and are tried again by themselves. */
    const val NO_MEMORY = "Waiting for free memory. Close other apps, then tap Translate now."
    const val NO_ROOM = "Not enough room on this phone to save the translation. Free up some space."
    const val STOPPED_WORKING = "The translator stopped working on this clip. Try again."
    fun deleted(language: String) = "$language was deleted from this phone while translating. Download it again."
    private val WAITS = setOf(NO_MEMORY, NO_ROOM)
    /** what saving a translation wants free, well over what it takes */
    private const val ROOM_TO_SAVE = 2_000_000L

    /** the free bytes where captions are kept */
    internal var room: () -> Long = CaptionStore::room
    /** Cancel and what the translator says of a job take turns, so nothing it says comes after a Cancel */
    private val turn = Any()

    private val state = MutableStateFlow<Map<Pair<String, String>, Status>>(emptyMap())
    val now: StateFlow<Map<Pair<String, String>, Status>> get() = state

    // "clip|language": asked for by the person; "Translate now" tapped; stopped with Cancel
    private val asked = MutableStateFlow<Set<String>>(emptySet())
    private val forced = MutableStateFlow<Set<String>>(emptySet())
    private val cancelled = MutableStateFlow<Set<String>>(emptySet())
    /** those stopped with Cancel, "clip|language": to be watched */
    val stopped: StateFlow<Set<String>> get() = cancelled
    /** asked and not tried since: a moment's wait for memory doesn't hold its first try */
    private val untried = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var kept: android.content.SharedPreferences? = null

    private fun key(clip: String, lang: String) = "$clip|$lang"

    internal fun load(context: android.content.Context) {
        val p = context.getSharedPreferences("captions", android.content.Context.MODE_PRIVATE)
        asked.value = p.getStringSet("translate", emptySet()).orEmpty().toSet()
        cancelled.value = p.getStringSet("translateStopped", emptySet()).orEmpty().toSet()
        kept = p
    }

    @Synchronized
    private fun remember() {
        kept?.edit { putStringSet("translate", asked.value); putStringSet("translateStopped", cancelled.value) }
    }

    /** The person asked for [lang] of [clip]: added it, or "Translate again". */
    fun ask(clip: String, lang: String) {
        val k = key(clip, lang)
        untried += k
        cancelled.update { it - k }
        asked.update { it + k }
        state.update { it - (clip to lang) }
        remember()
        CaptionMaker.look()
    }

    /** "Translate now": asked, and monitoring doesn't hold it either. */
    fun force(clip: String, lang: String) {
        forced.update { it + key(clip, lang) }
        ask(clip, lang)
    }

    /** "Cancel": not translated, by itself either, until asked again. What is translated already stays. */
    fun cancel(clip: String, lang: String) {
        val k = key(clip, lang)
        // (also in turn with the store, so no piece being translated is written after this)
        synchronized(CaptionStore) {
            synchronized(turn) {
                cancelled.update { it + k }
                asked.update { it - k }
                forced.update { it - k }
                untried -= k
                state.update { it - (clip to lang) }
            }
        }
        remember()
        CaptionMaker.look()
    }

    fun isAsked(clip: String, lang: String) = key(clip, lang) in asked.value
    fun isStopped(clip: String, lang: String) = key(clip, lang) in cancelled.value

    internal fun how(clip: String, lang: String) = when (key(clip, lang)) {
        in forced.value -> CaptionHow.FORCED
        in asked.value -> CaptionHow.ASKED
        else -> CaptionHow.AUTOMATIC
    }

    /** What holds a translation back now: [captionHold]'s reasons and words, with "Translate now" as the key it names. */
    internal fun hold(clip: String, lang: String, now: CaptionNow, other: String? = null, memoryRefused: Boolean = false, needsRoom: Boolean = true): CaptionHold? {
        val how = how(clip, lang)
        val first = key(clip, lang) in untried
        return captionHold(how, now, CaptionStore.loaded, other, memoryRefused = memoryRefused && (how == CaptionHow.AUTOMATIC || !first),
            needsRoom = needsRoom && !(how == CaptionHow.FORCED && first))
            ?.let { it.copy(why = it.why.replace("Generate now", "Translate now")) }
    }

    /** the engine, so the rest can be tried without it */
    internal interface Engine {
        fun open(first: String, second: String): Long
        fun translate(handle: Long, text: String): Translated?
        fun close(handle: Long)
        /** why [open] or [translate] just failed: "memory", the engine's own words, or "" */
        fun why(): String = ""
    }

    private object Real : Engine {
        override fun open(first: String, second: String) = TranslateNative.open(first, second)
        override fun translate(handle: Long, text: String) = TranslateNative.translate(handle, text)
        override fun close(handle: Long) = TranslateNative.close(handle)
        override fun why() = TranslateNative.why()
    }

    internal var engine: Engine? = null

    /** how long the first language's words are left alone before they are translated: the person may still be typing */
    internal var settleMs = 2000L
    private val seen = HashMap<String, Pair<Int, Long>>()

    private fun failed(key: Pair<String, String>) = state.value[key]?.why.let { it != null && it !in WAITS }

    /** Says how a job stands ([status] null: nothing to say), unless the person has cancelled it meanwhile. */
    private fun say(job: Job, status: Status?) = synchronized(turn) {
        val key = job.clip to job.lang
        if (!isStopped(job.clip, job.lang)) state.update { if (status == null) it - key else it + (key to status) }
    }

    fun tryAgain(clip: String, lang: String) = ask(clip, lang)

    /** for tests */
    internal fun forget() {
        state.value = emptyMap(); seen.clear(); engine = null; settleMs = 2000L; room = CaptionStore::room
        asked.value = emptySet(); forced.value = emptySet(); cancelled.value = emptySet(); untried.clear(); kept = null
    }

    private data class Job(val clip: String, val lang: String, val directions: List<String>)

    /** The one to do now: those asked for first, then the newest captions; null when nothing waits that nothing holds. */
    private fun next(skip: Set<Job>, phone: () -> CaptionNow): Job? {
        val here = ClipStore.recordings.value.flatMapTo(HashSet()) { r -> r.clips.map { it.id } }
        val waiting = ArrayList<Job>()
        for (c in CaptionStore.all.value.values.sortedByDescending { it.madeAt }) {
            if (c.clip !in here || c.tracks.isEmpty()) continue
            val followed = CaptionTracks.follow(c)
            if (followed !== c) CaptionStore.change(c.clip) { it?.let(CaptionTracks::follow) }
            for (t in followed.tracks) {
                if (CaptionTracks.pending(followed, t.lang).isEmpty()) {
                    // done: no longer something asked for
                    if (followed.lines.isNotEmpty() && isAsked(c.clip, t.lang)) done(c.clip, t.lang)
                    continue
                }
                val directions = Languages.directions(followed.language, t.lang) ?: continue
                val job = Job(c.clip, t.lang, directions)
                // downloaded again since it was deleted: nothing holds it any more
                if (state.value[c.clip to t.lang]?.gone == true && directions.all(LanguageStore::ready)) state.update { it - (c.clip to t.lang) }
                if (job in skip || isStopped(c.clip, t.lang) || failed(c.clip to t.lang) || !directions.all(LanguageStore::ready)) continue
                // words still changing are left a moment; not for what was just asked for
                val now = System.nanoTime()
                val words = followed.lines.hashCode()
                val last = seen[c.clip]
                // (a clip seen for the first time isn't held back)
                if (last == null) seen[c.clip] = words to now - settleMs * 1_000_000
                else if (last.first != words) seen[c.clip] = words to now
                if (!isAsked(c.clip, t.lang) && now - seen.getValue(c.clip).second < settleMs * 1_000_000) continue
                waiting += job
            }
        }
        val phoneNow = phone()
        return waiting.sortedByDescending { how(it.clip, it.lang) }.firstOrNull { hold(it.clip, it.lang, phoneNow, needsRoom = false) == null }
    }

    private fun done(clip: String, lang: String) {
        val k = key(clip, lang)
        if (k !in asked.value) return
        asked.update { it - k }
        forced.update { it - k }
        untried -= k
        remember()
    }

    /** Translates what is waiting until there is no more or something holds it back. On the captions thread. */
    internal fun pass(phone: () -> CaptionNow, memoryRefused: () -> Boolean = { false }, before: () -> Unit) {
        val engine = engine ?: Real.takeIf { TranslateNative.supported && !TranslateNative.cantRun.value } ?: return
        val done = HashSet<Job>()
        while (true) {
            val job = next(done, phone) ?: return
            done += job
            if (engine === Real && !TranslateNative.load()) return
            // whatever else is loaded goes first
            before()
            val short = hold(job.clip, job.lang, phone(), memoryRefused = memoryRefused())
            untried -= key(job.clip, job.lang)
            if (short != null) {
                if (short.kind == CaptionHoldKind.MEMORY) say(job, Status(why = NO_MEMORY))
                return
            }
            if (room() < ROOM_TO_SAVE) { say(job, Status(why = NO_ROOM)); return }
            say(job, Status(working = true))
            val folders = job.directions.map { LanguageStore.folder(it).path }
            val handle = runCatching { engine.open(folders[0], folders.getOrElse(1) { "" }) }.getOrElse { trouble(job, it.javaClass.simpleName); 0L }
            if (handle == 0L) {
                // damaged since it was checked: offered again, and the store says so. Else it was deleted, memory, or the engine
                if (job.directions.map(LanguageStore::check).any { it }) say(job, null)
                else failure(engine, job, phone, "")
                continue
            }
            try {
                val outcome = runCatching {
                    translate(engine, handle, job) { !isStopped(job.clip, job.lang) && hold(job.clip, job.lang, phone(), needsRoom = false) == null }
                }.getOrElse { trouble(job, it.javaClass.simpleName); Outcome.FAILED }
                when (outcome) {
                    Outcome.ALL -> { say(job, null); done(job.clip, job.lang) }
                    Outcome.LATER -> say(job, null)
                    Outcome.NO_ROOM -> say(job, Status(why = NO_ROOM))
                    Outcome.FAILED -> failure(engine, job, phone, lastText)
                }
            } finally {
                engine.close(handle)
            }
        }
    }

    private fun trouble(job: Job, detail: String) {
        AppLog.w("captions", "Translating clip ${job.clip.take(8)} into ${job.lang} failed: $detail")
    }

    /** The piece being translated, so the log can be kept free of the captions' words. */
    private var lastText = ""

    /** Says why the engine failed, as exactly as is known; the detail goes to the log, never the words. */
    private fun failure(engine: Engine, job: Job, phone: () -> CaptionNow, text: String) {
        val detail = runCatching { engine.why() }.getOrDefault("")
        // (what the engine says is logged only when none of the words are in it)
        val clean = text.split(Regex("\\s+")).none { it.length > 3 && detail.contains(it, ignoreCase = true) }
        trouble(job, if (detail.isEmpty()) "no reason given" else if (clean) detail.take(300) else "(the reason held caption words)")
        say(job, when {
            !job.directions.all(LanguageStore::ready) -> Status(why = deleted(Languages.name(job.lang)), gone = true)
            detail == "memory" || phone().lowMemory -> Status(why = NO_MEMORY)
            else -> Status(why = STOPPED_WORKING)
        })
    }

    private enum class Outcome { ALL, LATER, NO_ROOM, FAILED }

    private fun translate(engine: Engine, handle: Long, job: Job, may: () -> Boolean): Outcome {
        lastText = ""
        val c = CaptionStore.of(job.clip) ?: return Outcome.ALL
        val runs = CaptionTracks.pending(c, job.lang)
        for ((done, run) in runs.withIndex()) {
            val now = CaptionStore.of(job.clip) ?: return Outcome.ALL
            // the language was taken off the clip
            if (CaptionTracks.track(now, job.lang) == null) return Outcome.ALL
            // its download was removed
            if (!job.directions.all(LanguageStore::ready)) return Outcome.FAILED
            if (!may()) return Outcome.LATER
            if (room() < ROOM_TO_SAVE) return Outcome.NO_ROOM
            say(job, Status(working = true, percent = done * 100 / runs.size))
            lastText = CaptionTracks.words(run, c.language)
            val made = engine.translate(handle, lastText) ?: return Outcome.FAILED
            val lines = CaptionShare.lines(run, c.language, job.lang, made) { UUID.randomUUID().toString().take(8) }
            // (cancelled while this piece was being made: it isn't written)
            CaptionStore.change(job.clip) { it?.takeUnless { isStopped(job.clip, job.lang) }?.let { latest -> CaptionTracks.apply(latest, job.lang, run, lines) } }
        }
        return Outcome.ALL
    }
}
