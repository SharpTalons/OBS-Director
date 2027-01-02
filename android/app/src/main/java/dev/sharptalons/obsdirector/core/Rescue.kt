package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.audio.Adts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.sqrt

/**
 * Puts the recordings list back together from what is still on the phone, and from the PC's lists. It only reads files;
 * what it finds is only ever added: an entry or a clip that is there is never replaced, apart from the parts of it an
 * earlier rescue had to guess ([Clip.guessed]).
 */
object Rescue {
    /** what a clip made from its sound alone doesn't know; "sound" goes as soon as anything else is heard of it */
    val GUESS = listOf("sound", "times", "note", "tags", "number", "name", "favourite")
    /** and one known only from the log: which clip on the PC it is, too */
    private val LOGGED = GUESS + "id"
    /** every mark there is; "exact": its times are a Clip Studio project's own, which the PC's replace only when they differ in length */
    private val MARKS = LOGGED + "exact"
    private const val SPARE = dev.sharptalons.obsdirector.audio.ClipAudio.SPARE_MS
    private val json = Json { ignoreUnknownKeys = true }

    data class OwnName(val entry: String, val clip: String, val at: Long)
    private val OWN = Regex("^(.+)-((?:booth-)?[A-Za-z0-9_]+)-(\\d{6,})\\.m4a$")
    /** A clip's own copy is "<entry>-<clip id>-<when it was cut>.m4a". */
    fun ownName(name: String): OwnName? = OWN.matchEntire(name)?.let { OwnName(it.groupValues[1], it.groupValues[2], it.groupValues[3].toLong()) }

    private val PIECE = Regex("^(.+)-(\\d{3,})\\.(aac|m4a)$")
    /** A piece of session sound is "<session>-<number>.aac"; anything else is an older version's one file. */
    fun piece(name: String): Pair<String, Int> = PIECE.matchEntire(name)?.let {
        // its new sound with OBS's in it ([SessionSwap]) stands for the session from the start
        it.groupValues[1] to if (Swapper.isSwapName(name)) 0 else it.groupValues[2].toInt()
    }
        ?: (name.substringBeforeLast('.') to 0)

    private fun isSound(f: File) = f.length() > 0 && (f.name.endsWith(".aac") || f.name.endsWith(".m4a"))

    /**
     * Whether something of an entry that isn't in [list] is on the phone (a clip's or a session's sound, a session's
     * loudness, a Clip Studio project), and the person didn't delete it.
     */
    fun orphans(dir: File, list: List<Recording>, gone: Deleted, keep: Set<String>): Boolean {
        fun files(folder: String) = File(dir, folder).listFiles().orEmpty().filter { "$folder/${it.name}" !in keep }
        val ids = list.flatMap { r -> r.clips.flatMap { listOf(it.id, it.was) } }.toSet()
        val own = list.flatMap { r -> r.clips.map { it.ownFile } }.toSet()
        if (files("clipaudio").any { f ->
                val n = ownName(f.name)
                n != null && f.length() > 0 && f.name !in own && n.clip !in ids && n.clip !in gone.clips && n.entry !in gone.entries
            }) return true
        val listed = list.flatMap { r -> r.audioSegments().map { it.name } + r.silence?.files.orEmpty() }.toSet()
        val entries = list.map { it.file }.toSet()
        if (files("sessions").any { f ->
                isSound(f) && f.name !in listed && piece(f.name).first.let { it !in entries && it !in gone.entries }
            }) return true
        val loudness = LoudnessFiles(File(dir, "loudness"))
        val values = (entries + gone.entries).map { loudness.fileOf(it).name }.toSet()
        if (files("loudness").any { it.name.endsWith(".bin") && it.name !in values }) return true
        return files("studio").any { f ->
            // a project's file is named after its key, so for one of a known clip there is nothing to open
            if (f.name.substringBeforeLast('-').split('_').any { it.isNotEmpty() && (it in ids || it in gone.clips || it.startsWith("booth-")) })
                return@any false
            val bits = (if (f.name.endsWith(".json")) read(f) as? JsonObject else null)?.str("key")?.split('|') ?: return@any false
            val id = bits.getOrNull(1).orEmpty()
            id.isNotEmpty() && !id.startsWith("booth-") && id !in ids && id !in gone.clips && bits[0] !in gone.entries
        }
    }

    // ------------------------------------------------------------- lengths of sound files

    /** How long [f] plays, in ms; null when it can't be told (an unfinished file). Reads only. */
    fun lengthOf(f: File): Long? = if (f.name.endsWith(".aac"))
        Adts.count(f).takeIf { it > 0 }?.let { Adts.durationMs(it, dev.sharptalons.obsdirector.audio.AudioEngine.RATE) }
    else mp4Length(f)

    private fun mp4Length(file: File): Long? = runCatching {
        RandomAccessFile(file, "r").use { f ->
            fun find(from: Long, to: Long, type: String): Pair<Long, Long>? {
                var at = from
                while (at + 8 <= to) {
                    f.seek(at)
                    var size = f.readInt().toLong() and 0xffffffffL
                    val name = ByteArray(4).also { f.readFully(it) }.toString(Charsets.ISO_8859_1)
                    var head = 8L
                    if (size == 1L) { size = f.readLong(); head = 16 }
                    if (size == 0L) size = to - at
                    if (size < head || at + size > to) return null
                    if (name == type) return (at + head) to (at + size)
                    at += size
                }
                return null
            }
            val moov = find(0, f.length(), "moov") ?: return null
            val mvhd = find(moov.first, moov.second, "mvhd") ?: return null
            f.seek(mvhd.first)
            val long = f.readByte().toInt() == 1
            f.skipBytes(3 + if (long) 16 else 8)
            val scale = f.readInt().toLong()
            val length = if (long) f.readLong() else f.readInt().toLong() and 0xffffffffL
            if (scale <= 0 || length <= 0) null else length * 1000 / scale
        }
    }.getOrNull()

    /**
     * Where in [session] (one loudness value per 100 ms) the clip's loudness [clip] sits: the index, only when one place
     * fits clearly better than every other.
     */
    fun match(session: List<Float>, clip: FloatArray): Int? {
        val n = clip.size
        if (n < 50 || session.size < n) return null
        val s = session.toFloatArray()
        if (spread(clip) < 1e-4) return null
        // first roughly: both taken in blocks of up to a second, then finely around the places that look best
        val block = (n / 60).coerceIn(1, 10)
        val rough = if (block == 1) Scored(s, clip, 0, s.size - n, 1) else {
            val means = FloatArray(s.size - block + 1)
            var sum = 0.0
            for (i in s.indices) { sum += s[i]; if (i >= block) sum -= s[i - block]; if (i >= block - 1) means[i - block + 1] = (sum / block).toFloat() }
            val small = FloatArray(n / block) { j -> var t = 0f; for (i in j * block until (j + 1) * block) t += clip[i]; t / block }
            Scored(means, small, 0, s.size - n, maxOf(1, block / 5), block)
        }
        val places = ArrayList<Int>()
        val left = rough.score.copyOf()
        while (places.size < 30) {
            var top = 0
            for (i in left.indices) if (left[i] > left[top]) top = i
            if (left[top] == -2f) break
            val at = rough.at(top)
            places += at
            for (i in left.indices) if (kotlin.math.abs(rough.at(i) - at) <= 20) left[i] = -2f
        }
        // (25 on each side takes in the flank of a peak, where the next best place is often found)
        val fine = places.map { Scored(s, clip, maxOf(0, it - 25 - block), minOf(s.size - n, it + 25 + block), 1) }
        var best = -1
        var high = -2f
        for (f in fine) for (i in f.score.indices) if (f.score[i] > high) { high = f.score[i]; best = f.at(i) }
        if (best < 0 || high < 0.9f) return null
        var other = 0f
        for (f in fine) for (i in f.score.indices) if (kotlin.math.abs(f.at(i) - best) > 20 && f.score[i] > other) other = f.score[i]
        return best.takeIf { high - other >= 0.03f }
    }

    private fun spread(v: FloatArray): Double {
        val mean = v.average()
        return v.sumOf { (it - mean) * (it - mean) } / v.size
    }

    /** How well [clip] fits [session] (their correlation) from each offset [from]..[to], [step] apart; its values are [apart] places apart. */
    private class Scored(session: FloatArray, clip: FloatArray, private val from: Int, to: Int, private val step: Int, apart: Int = 1) {
        fun at(i: Int) = from + i * step
        val score = FloatArray((to - from) / step + 1).also { score ->
            val k = clip.size
            val mean = clip.average().toFloat()
            val c = FloatArray(k) { clip[it] - mean }
            var cc = 0f
            for (v in c) cc += v * v
            for (i in score.indices) {
                var at = from + i * step
                var sum = 0f
                var sq = 0f
                var dot = 0f
                for (j in 0 until k) {
                    val v = session[at]
                    sum += v; sq += v * v; dot += c[j] * v
                    at += apart
                }
                val vv = sq - sum * sum / k
                if (vv / k >= 1e-4f && cc > 0f) score[i] = dot / sqrt(cc * vv)
            }
        }
    }

    // ------------------------------------------------------------- adding, never replacing

    /** [base] with what [found] has that it lacks. */
    fun merge(base: List<Recording>, found: List<Recording>, gone: Deleted, exists: (String) -> Boolean = { true },
              ownExists: (String) -> Boolean = { true }): List<Recording> {
        var out = base
        var changed = false
        // every id a clip has gone by
        val known = HashSet<String>()
        fun names(c: Clip) = listOfNotNull(c.id, c.was.ifEmpty { null })
        for (r in base) for (c in r.clips) known += names(c)
        for (inc in found) {
            if (inc.file in gone.entries) continue
            val have = out.firstOrNull { it.file == inc.file }
            if (have?.live == true) continue
            val fresh = inc.clips.filter { c -> names(c).none { it in gone.clips || it in known } && known.addAll(names(c)) }
            if (have == null) {
                // an entry with nothing left of it isn't brought back
                if (fresh.isEmpty() && inc.obs.isEmpty() && inc.audioSegments().none { exists(it.name) }) continue
                out = out + inc.copy(live = false, clips = fresh.sortedBy { it.startMs })
                changed = true
            } else {
                val ids = have.clips.map { it.id }.toSet()
                // a list from before minutes were filled in: its moments are later now
                val lacking = SwapPlan.lacking(have, inc)
                @Suppress("NAME_SHADOWING")
                val fresh = fresh.map { SwapPlan.later(it, lacking) }
                val theirs = inc.clips.associateBy { it.id }.mapValues { SwapPlan.later(it.value, lacking) }
                val renamed = inc.clips.filter { it.was.isNotEmpty() }.associateBy { it.was }
                val filled = have.clips.map { c ->
                    // the PC has said which clip this is
                    renamed[c.id]?.takeIf { it.id !in ids }?.let { t -> return@map fill(c, t).copy(id = t.id, was = c.id) }
                    val t = theirs[c.id] ?: theirs[c.was] ?: return@map c
                    // its own copy was lost track of, and the rescue found one
                    val found = t.ownFile.isNotEmpty() && t.ownFile != c.ownFile && ownExists(t.ownFile) && (c.ownFile.isEmpty() || !ownExists(c.ownFile))
                    fill(if (found) c.copy(ownFile = t.ownFile, ownFromMs = t.ownFromMs, ownToMs = t.ownToMs, rebuilt = true) else c, t)
                }
                var next = have.copy(clips = (filled + fresh).sortedBy { it.startMs })
                val names = have.segments.map { it.name }.toSet()
                val let = have.silence?.files.orEmpty().toSet()
                val segments = inc.segments.filter { s -> s.name !in names && s.name !in let && have.segments.none { it.startMs < s.endMs && it.endMs > s.startMs } }
                if (segments.isNotEmpty()) next = next.copy(segments = (next.segments + segments).sortedBy { it.startMs },
                    durationMs = maxOf(next.durationMs, segments.maxOf { it.endMs }))
                if (next.envelope.isEmpty() && inc.envelope.isNotEmpty()) next = next.copy(envelope = inc.envelope)
                if (next.obs.isEmpty() && inc.obs.isNotEmpty()) next = next.copy(obs = inc.obs)
                // the entry as it really was, over one pieced together
                if (have.rebuilt && !inc.rebuilt) next = next.copy(startedAt = inc.startedAt, obs = inc.obs.ifEmpty { next.obs },
                    durationMs = maxOf(next.durationMs, inc.durationMs), sessionGaps = inc.sessionGaps, gaps = inc.gaps, rebuilt = false)
                if (next != have) { out = out.map { if (it.file == have.file) next else it }; changed = true }
            }
        }
        return if (changed) out.sortedByDescending { it.startedAt } else base
    }

    /** What [have] had to guess, taken from [from] where that one knows it, or has something where [have] has nothing. */
    private fun fill(have: Clip, from: Clip): Clip {
        if (have.guessed.isEmpty()) return have
        val known = have.guessed.filter { it !in from.guessed }.toSet()
        var c = have
        fun both(field: String) = field in have.guessed && field in from.guessed
        if (both("note") && c.note.isBlank()) c = c.copy(note = from.note)
        if (both("tags") && c.tags.isEmpty()) c = c.copy(tags = from.tags)
        if (both("number") && c.number == 0) c = c.copy(number = from.number)
        if (both("name") && c.name.isEmpty()) c = c.copy(name = from.name)
        // a project's own times have been found for it
        if ("times" in have.guessed && "exact" in from.guessed && "exact" !in have.guessed) c = c.copy(startMs = from.startMs, endMs = from.endMs,
            skips = from.skips, unplaced = from.unplaced, ownFromMs = from.ownFromMs, ownToMs = from.ownToMs, guessed = c.guessed + "exact")
        if (known.isEmpty() && c == have) return have
        if ("times" in known) {
            val length = from.endMs - from.startMs
            val own = c.ownToMs - c.ownFromMs
            val lead = minOf(SPARE, maxOf(0, own - length))
            val same = from.ownFile == c.ownFile
            c = c.copy(startMs = from.startMs, endMs = from.endMs, skips = from.skips, unplaced = from.unplaced,
                ownFromMs = if (c.ownFile.isEmpty()) from.ownFromMs else if (same) from.ownFromMs else maxOf(0, from.startMs - lead),
                ownToMs = if (c.ownFile.isEmpty()) from.ownToMs else if (same) from.ownToMs else maxOf(0, from.startMs - lead) + own)
        }
        if ("note" in known) c = c.copy(note = from.note)
        if ("tags" in known) c = c.copy(tags = from.tags)
        if ("number" in known) c = c.copy(number = from.number)
        if ("name" in known) c = c.copy(name = from.name, pc = from.pc.ifBlank { c.pc })
        if ("favourite" in known) c = c.copy(favourite = from.favourite)
        return c.copy(guessed = c.guessed - known - "sound")
    }

    // ------------------------------------------------------------- what is on the phone

    /** A thing another file says of one clip. Times are in the session ([obs] false) or in OBS recording [file]. */
    data class Hint(val file: String, val clip: String, val obs: Boolean, val fromMs: Long = 0, val toMs: Long = 0,
                    val skips: List<Skip> = emptyList(), val note: String? = null, val tags: List<String>? = null,
                    val number: Int? = null, val name: String? = null,
                    /** known to be a clip of this phone, so it may come back even without any sound */
                    val own: Boolean = false,
                    /** the PC's own word; what the phone's other files say stays marked as guessed, for the PC to correct */
                    val strong: Boolean = false,
                    /** when this was written down; 0: not known */
                    val at: Long = 0)

    private fun read(f: File) = runCatching { json.parseToJsonElement(f.readText()) }.getOrNull()
    private fun JsonObject.str(k: String) = runCatching { this[k]?.jsonPrimitive?.content }.getOrNull()
    private fun JsonObject.long(k: String) = runCatching { this[k]?.jsonPrimitive?.longOrNull }.getOrNull()
    private fun JsonObject.skips() = runCatching {
        this["skips"]!!.jsonArray.map { val o = it.jsonObject; Skip(o.long("fromMs")!!, o.long("toMs")!!) }
    }.getOrDefault(emptyList())

    private val NAMED = Regex("\\b[Cc]lip (\\d{1,4})(?: [–-] (.*?))?(?:\\.mp4)?$")

    /** videos.json, the videos waited for, the lists sent to the PC, and Clip Studio's projects, the best first. */
    fun hints(dir: File): List<Hint> = studio(dir) + sent(dir) + videos(dir)

    private fun studio(dir: File): List<Hint> = File(dir, "studio").listFiles().orEmpty()
        .filter { it.name.endsWith(".json") || it.name.endsWith(".json.tmp") }
        .mapNotNull { f -> (read(f) as? JsonObject)?.let { it to (it.long("updatedAt") ?: f.lastModified()) } }
        .sortedByDescending { it.second }
        .mapNotNull { (o, written) ->
            val bits = o.str("key")?.split('|') ?: return@mapNotNull null
            val id = bits.getOrNull(1)?.takeIf { it.isNotBlank() && !it.startsWith("booth-") } ?: return@mapNotNull null
            val from = o.long("clipStart") ?: 0
            val to = o.long("clipEnd") ?: 0
            if (to <= from) return@mapNotNull null
            val skips = runCatching { o["clipSkips"]!!.jsonArray.map { val s = it.jsonObject; Skip(s.long("fromMs")!!, s.long("toMs")!!) } }.getOrDefault(emptyList())
            // a project of a video is in the OBS recording's times
            Hint(bits[0], id, obs = o.str("kind") == StudioProject.VIDEO && o["soundBased"]?.toString() != "true", fromMs = from, toMs = to, skips = skips, at = written)
        }

    private fun sent(dir: File): List<Hint> {
        val all = read(File(dir, "sent-lists.json")) as? JsonObject ?: return emptyList()
        return all.entries.flatMap { (file, v) ->
            val o = v as? JsonObject ?: return@flatMap emptyList()
            val sigs = o["sigs"] as? JsonObject
            val at = o.long("at")?.takeIf { it > 1_000_000_000_000 } ?: File(dir, "sent-lists.json").lastModified()
            val ids = (o["ids"] as? JsonArray)?.mapNotNull { runCatching { it.jsonPrimitive.content }.getOrNull() }.orEmpty()
            (ids + sigs?.keys.orEmpty()).distinct().map { id ->
                // "start,end,cut,cut,|number|note|tags" ([ClipLists.signature])
                val parts = runCatching { sigs?.get(id)?.jsonPrimitive?.content?.split('|') }.getOrNull()
                if (parts == null || parts.size < 4) return@map Hint(file, id, obs = true, at = at)
                val times = parts[0].split(',').filter { it.isNotEmpty() }
                Hint(file, id, obs = true, fromMs = times.getOrNull(0)?.toLongOrNull() ?: 0, toMs = times.getOrNull(1)?.toLongOrNull() ?: 0,
                    skips = times.drop(2).mapNotNull { s -> val (a, b) = s.substringBefore('-') to s.substringAfter('-'); Skip(a.toLongOrNull() ?: return@mapNotNull null, b.toLongOrNull() ?: return@mapNotNull null) },
                    note = parts.subList(2, parts.size - 1).joinToString("|"), tags = parts.last().split(',').filter { it.isNotEmpty() },
                    number = parts[1].toIntOrNull()?.takeIf { it > 0 }, name = file.substringBeforeLast('.'), own = true, at = at)
            }
        }
    }

    private fun videos(dir: File): List<Hint> = listOf("videos.json", "videos-wanted.json").flatMap { store ->
        (read(File(dir, store)) as? JsonArray)?.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val file = o.str("obsFile") ?: return@mapNotNull null
            val id = o.str("clipId")?.takeIf { it.isNotBlank() && !it.startsWith("booth-") } ?: return@mapNotNull null
            val named = NAMED.find(o.str("name") ?: o.str("title").orEmpty())
            val from = o.long("fromMs") ?: 0
            val to = o.long("toMs") ?: 0
            Hint(file, id, obs = true, fromMs = from, toMs = to, skips = o.skips(),
                note = named?.let { it.groupValues[2] }, number = named?.groupValues?.get(1)?.toInt(),
                name = file.substringBeforeLast('.'), own = store == "videos.json" && to > from, at = File(dir, store).lastModified())
        }.orEmpty()
    }

    /** The PC's lists, as hints. Only this phone's own clips may come back without sound. */
    fun pcHints(lists: Map<String, List<BoothClip>>, device: String): List<Hint> = lists.flatMap { (file, clips) ->
        clips.filter { it.state != "dismissed" }.map { b ->
            Hint(file, b.id, obs = true, fromMs = b.fromMs, toMs = b.toMs, skips = b.skips, note = b.title, tags = b.tags,
                number = b.n.takeIf { it > 0 }, name = file.substringBeforeLast('.'), own = device.isNotBlank() && b.by == device, strong = true)
        }
    }

    // ------------------------------------------------------------- the rescue

    private fun dateIn(name: String, pattern: String, regex: Regex): Long? =
        regex.find(name)?.let { m -> runCatching { SimpleDateFormat(pattern, Locale.US).parse(m.value)?.time }.getOrNull() }

    private fun sessionDate(id: String) = if (id.startsWith("session-")) dateIn(id, "yyyyMMdd-HHmmss", Regex("\\d{8}-\\d{6}")) else null

    private val DAY = Regex("(?<!\\d)(20\\d{2})([-_]?)(\\d{2})\\2(\\d{2})(?!\\d)")
    private val TIME = Regex("(?<!\\d)(\\d{1,2})([-._])(\\d{2})\\2(\\d{2})(?!\\d)(?:[ _-]?([AaPp])[Mm](?![A-Za-z]))?")

    /**
     * When a recording named [name] began, by the date and the time in it, wherever they stand and whatever is between
     * them; null unless both are there and can be.
     */
    fun nameDate(name: String): Long? {
        fun at(y: Int, month: Int, day: Int, h: Int, m: Int, s: Int): Long? = runCatching {
            java.util.Calendar.getInstance().run { isLenient = false; clear(); set(y, month - 1, day, h, m, s); timeInMillis }
        }.getOrNull()
        // noon, which every day has
        val date = DAY.findAll(name).firstOrNull { d -> at(d.groupValues[1].toInt(), d.groupValues[3].toInt(), d.groupValues[4].toInt(), 12, 0, 0) != null }
            ?: return null
        val (y, _, month, day) = date.destructured
        // (the date blanked out, so its digits aren't read as a time; everything stays where it was)
        val rest = name.replaceRange(date.range, " ".repeat(date.value.length))
        val times = TIME.findAll(rest).mapNotNull { t ->
            val (hours, _, minutes, seconds, half) = t.destructured
            var h = hours.toInt()
            if (half.isEmpty()) { if (hours.length < 2) return@mapNotNull null }
            else if (h !in 1..12) return@mapNotNull null
            else h = h % 12 + if (half.equals("p", ignoreCase = true)) 12 else 0
            at(y.toInt(), month.toInt(), day.toInt(), h, minutes.toInt(), seconds.toInt())?.let { t.range to it }
        }.toList()
        fun beside(from: Int, to: Int) = from <= to && name.substring(from, to).all { it.isWhitespace() || it in "_.,-T" }
        fun next(t: IntRange) = beside(date.range.last + 1, t.first) || beside(t.last + 1, date.range.first)
        // a title may hold a time too: the one bracketed as the date is, else the one right by it, else the last
        val bracket = bracketOf(name, date.range.first)
        val alike = times.filter { bracket != null && bracketOf(name, it.first.first) == bracket }
        val of = alike.ifEmpty { times }
        return (of.firstOrNull { next(it.first) && it.first.first > date.range.first } ?: of.firstOrNull { next(it.first) } ?: of.lastOrNull())?.second
    }

    /** The kind of bracket [at] stands in; null outside any. */
    private fun bracketOf(name: String, at: Int): Char? {
        var closed = 0
        for (i in at - 1 downTo 0) when (name[i]) {
            ')', ']', '}' -> closed++
            '(', '[', '{' -> if (closed == 0) return name[i] else closed--
        }
        return null
    }

    /** When OBS recording [file] began: the PC's own word ([starts]) over its name; null when neither says. */
    private fun startOf(file: String, starts: Map<String, Long>) = starts[file]?.takeIf { it > 0 } ?: nameDate(file)

    /**
     * [base] with everything that can be got back added to it. [envelopeOf] reads a sound file's loudness (one value per
     * 100 ms) to find where a clip sits in its session; [pc] is what the PC's lists say ([pcHints]), once connected.
     */
    fun run(dir: File, base: List<Recording>, gone: Deleted, envelopeOf: (File) -> FloatArray? = { null },
            pc: List<Hint> = emptyList(), starts: Map<String, Long> = emptyMap()): List<Recording> {
        val sessions = File(dir, "sessions")
        val exists = { name: String -> File(sessions, name).isFile }
        var out = base
        for (f in ListCopies.all(dir)) {
            val list = runCatching { ListCopies.salvage(f.readText()) }.getOrDefault(emptyList())
            out = merge(out, list.map { it.copy(live = false) }, gone, exists)
        }
        out = merge(out, pieces(dir, out, gone), gone, exists)
        val log = RescueLog.read(dir)
        val used = HashSet<LogClip>()
        out = own(dir, out, gone, envelopeOf, log, used, starts)
        out = running(dir, out, gone)
        out = apply(dir, out, pc + hints(dir), gone, starts)
        out = logged(dir, out, gone, log, used)
        return settle(dir, noted(out, log.notes), starts)
    }

    // ------------------------------------------------------------- putting right what was written

    /**
     * [list] with what an earlier rescue got wrong about when things were put right: the entries' starts, the recordings'
     * clips that belong in a session that is there, and the clips whose place was only estimated. Nothing is made twice or
     * taken away, and done again it changes nothing. [starts] and [lengths] are what the PC says of its recordings.
     */
    fun heal(dir: File, list: List<Recording>, gone: Deleted, starts: Map<String, Long>, lengths: Map<String, Long> = emptyMap(),
             pc: List<Hint> = emptyList(), hidden: Set<String> = emptySet(), known: Set<String> = emptySet()): List<Recording> =
        settle(dir, apply(dir, settle(dir, list, starts, lengths, hidden, known), pc + hints(dir), gone, starts), starts, lengths, hidden, known)

    /** The dates, then the sessions' lost stretches of recording ([Recorded]), then the moves. */
    private fun settle(dir: File, list: List<Recording>, starts: Map<String, Long>, lengths: Map<String, Long> = emptyMap(),
                       hidden: Set<String> = emptySet(), known: Set<String> = emptySet()): List<Recording> =
        moved(dir, Recorded.stretches(dir, dated(dir, list, starts), starts, lengths, hidden, known), lengths)

    private fun dated(dir: File, list: List<Recording>, starts: Map<String, Long>): List<Recording> {
        val written by lazy { hints(dir).filter { it.at > 0 }.groupBy { it.file } }
        return list.map { r ->
            // a session's name says when it began
            if (!r.rebuilt || r.live || r.session) return@map r
            val known = startOf(r.file, starts)
            val start = known ?: earliest(dir, r, written[r.file].orEmpty())
            val clips = r.clips.map { c ->
                // made by a rescue: its time of making is when it happened
                if (c.rebuilt && "id" !in c.guessed && (c.guessed.isNotEmpty() || c.createdAt == r.startedAt)) c.copy(createdAt = start + c.startMs) else c
            }
            val next = r.copy(startedAt = start, startGuessed = known == null, clips = clips)
            if (next == r) r else next
        }
    }

    /** The earliest thing known about an entry whose start nothing says: never later than what it has. */
    private fun earliest(dir: File, r: Recording, hints: List<Hint>): Long {
        val sounds = r.clips.filter { it.ownFile.isNotEmpty() }.flatMap { c ->
            val f = File(dir, "clipaudio/${c.ownFile}")
            listOfNotNull(ownName(c.ownFile)?.let { it.at - maxOf(0, c.ownToMs - c.ownFromMs) }, f.lastModified().takeIf { it > 0 })
        }
        // a sound file of one of its clips that the list has lost track of
        val others = File(dir, "clipaudio").listFiles().orEmpty().mapNotNull { f -> ownName(f.name)?.takeIf { n -> r.clips.any { it.id == n.clip } }?.at }
        return (sounds + others + hints.map { it.at } + r.startedAt).filter { it > 0 }.minOrNull() ?: r.startedAt
    }

    /** A recording's own entry holds clips a session has the time of: they go into it, as they are, and the empty entry goes. */
    private fun moved(dir: File, list: List<Recording>, lengths: Map<String, Long>): List<Recording> {
        val sessions = File(dir, "sessions")
        var out = list
        for (from in list) {
            if (!from.rebuilt || from.live || from.session || from.startGuessed || from.audioFile != null) continue
            val file = from.file
            var left = from.clips
            for (c in from.clips) {
                data class Place(val s: Recording, val at: Long, val exact: Boolean, val covered: Boolean)
                val places = out.filter { it.session && !it.live }.mapNotNull { s ->
                    val exact = s.fromObsFile(file, c.startMs)
                    val at = exact ?: (from.startedAt + c.startMs - s.startedAt)
                    val length = maxOf(s.durationMs, s.segments.maxOfOrNull { it.endMs } ?: 0)
                    if (at < 0 || at >= length) return@mapNotNull null
                    // OBS records one file at a time
                    if (exact == null && s.obs.any { it.file != file && it.fromMs < at + c.lengthMs && it.toMs > at }) return@mapNotNull null
                    Place(s, at, exact != null, ClipCopy.covered(s.audioSegments(), at, at + c.lengthMs) { File(sessions, it).isFile })
                }
                // by the clocks alone only where the session's sound holds it
                val p = places.filter { it.exact || it.covered }.maxByOrNull { (if (it.exact) 2 else 0) + if (it.covered) 1 else 0 } ?: continue
                val d = p.at - c.startMs
                val own = c.ownFile.isNotEmpty()
                // times the person set: they keep the sound they were set by
                val mine = c.ownOnly || "times" !in c.guessed && !c.timed && !asSourceLeft(c)
                val clip = shifted(c, d).copy(
                    // where its own copy lies is only as good as the two clocks, until its sound is matched
                    unplaced = own && !mine && (c.unplaced || !p.exact),
                    ownOnly = own && mine && (c.unplaced || c.ownOnly || !p.exact),
                    timed = c.timed || own && !mine && "times" !in c.guessed)
                // the next recording known to have begun: this one had ended by then
                val next = list.filter { !it.session && !it.startGuessed && it.file != file && it.startedAt > from.startedAt }.minOfOrNull { it.startedAt }
                out = out.map { r ->
                    // there already (a source had it in both): once
                    if (r.file != p.s.file) r else r.copy(clips = (if (r.clips.any { it.id == c.id }) r.clips else r.clips + clip).sortedBy { it.startMs },
                        obs = spanned(r, file, clip, from, lengths[file] ?: 0, next?.let { it - r.startedAt }))
                }
                left = left - c
            }
            if (left.size == from.clips.size) continue
            out = if (left.isEmpty() && from.segments.isEmpty()) out.filter { it.file != file } else out.map { if (it.file == file) it.copy(clips = left) else it }
        }
        return if (out == list) list else out.sortedByDescending { it.startedAt }
    }

    /**
     * Whether [c]'s estimated place may be bettered: it is still guessed or a source's, not the person's. The version
     * before took "times" off the guesses both when the person changed them and when the PC gave them: only the second
     * also took the name (which the person can't set) and left the clip exactly where the estimate had put it.
     */
    fun movable(c: Clip) = c.unplaced && ("times" in c.guessed || c.timed || asSourceLeft(c))

    private fun asSourceLeft(c: Clip) = "name" !in c.guessed && c.ownFile.isNotEmpty() && c.startMs - c.ownFromMs == SPARE &&
        kotlin.math.abs(c.ownToMs - c.ownFromMs - c.lengthMs - 2 * SPARE) <= 3_000

    /** [c] moved [d] ms along its entry's time, its cut-outs and sound files with it. */
    fun shifted(c: Clip, d: Long): Clip {
        fun at(ms: Long) = maxOf(0, ms + d)
        return c.copy(startMs = at(c.startMs), endMs = at(c.endMs), skips = c.skips.map { Skip(at(it.fromMs), at(it.toMs)) },
            ownFromMs = if (c.ownFile.isEmpty()) 0 else at(c.ownFromMs), ownToMs = if (c.ownFile.isEmpty()) 0 else at(c.ownToMs),
            repairedFromMs = if (c.repairedFile.isEmpty()) 0 else at(c.repairedFromMs), repairedToMs = if (c.repairedFile.isEmpty()) 0 else at(c.repairedToMs))
    }

    /**
     * Session [s]'s OBS stretches, with one of recording [file] round clip [c] if it has none there. Where the PC hasn't
     * said how long it was ([length] 0), it runs on to the next recording ([next], in session time) or the session's end,
     * so the session's sound stays within reach.
     */
    private fun spanned(s: Recording, file: String, c: Clip, from: Recording, length: Long, next: Long?): List<ObsSpan> {
        if (s.fromObsFile(file, from.clips.firstOrNull { it.id == c.id }?.startMs ?: -1) != null) return s.obs
        if (s.obs.any { it.fromMs < c.endMs && it.toMs > c.startMs }) return s.obs
        // the session time of the recording's first moment
        val zero = from.startedAt - s.startedAt
        val a = maxOf(0, zero, s.obs.filter { it.toMs <= c.startMs }.maxOfOrNull { it.toMs } ?: 0)
        val long = maxOf(s.durationMs, c.endMs)
        val ends = if (length > 0) zero + maxOf(length, from.durationMs) else maxOf(zero + from.durationMs, next ?: long)
        val b = minOf(long, maxOf(c.endMs, ends), s.obs.filter { it.fromMs >= c.endMs }.minOfOrNull { it.fromMs } ?: long)
        return (s.obs + ObsSpan(file, a, b, maxOf(0, a - zero))).sortedBy { it.fromMs }
    }

    private fun logId(c: LogClip) = "%08x".format("${c.session}@${c.startMs}".hashCode())

    /** Clips only the log knows of, where the session's sound holds them. Nothing doubled: one already there stands for it. */
    private fun logged(dir: File, list: List<Recording>, gone: Deleted, log: RescueLog, used: Set<LogClip>): List<Recording> {
        val sessions = File(dir, "sessions")
        var out = list
        var back = 0
        var short = 0
        var deleted = 0
        var unsure = 0
        for (lc in log.clips.filter { it !in used }.sortedBy { it.begunAt }) {
            val id = logId(lc)
            if (lc.session in gone.entries || id in gone.clips) { deleted++; continue }
            val length = lc.lengthMs
            if (length != null && length < 3000) { short++; continue }
            val r = out.firstOrNull { it.file == lc.session && !it.live }
            val end = lc.startMs + (length ?: 0)
            if (r != null && r.clips.any { c ->
                    val shared = minOf(c.endMs, end) - maxOf(c.startMs, lc.startMs)
                    c.id == id || c.was == id || kotlin.math.abs(c.startMs - lc.startMs) <= 15_000 ||
                        length != null && shared * 2 >= minOf(c.lengthMs, length)
                }) continue
            if (length == null || r == null || !ClipCopy.covered(r.audioSegments(), lc.startMs, end) { File(sessions, it).isFile }) { unsure++; continue }
            val made = Clip(id, lc.startMs, end, createdAt = lc.begunAt, rebuilt = true, guessed = LOGGED)
            out = out.map { if (it.file == r.file) it.copy(clips = (it.clips + made).sortedBy { c -> c.startMs }) else it }
            back++
        }
        if (log.clips.isNotEmpty()) AppLog.i("rescue", "The log knows ${log.clips.size} clips: ${used.size} placed their sound files, $back more made from " +
            "the session's sound, left out $short taps under 3 s, $deleted deleted, $unsure with no length or no sound.")
        return out
    }

    /** A note the log saw saved, only where one clip alone has that number. */
    private fun noted(list: List<Recording>, notes: Map<Int, String>): List<Recording> {
        val numbers = list.flatMap { it.clips }.groupingBy { it.number }.eachCount()
        return list.map { r -> r.copy(clips = r.clips.map { c ->
            val note = notes[c.number]
            if (note != null && "note" in c.guessed && c.note.isBlank() && numbers[c.number] == 1) c.copy(note = note, guessed = c.guessed - "sound") else c
        }) }
    }

    private fun loudnessOf(dir: File, entry: String): List<Float> = LoudnessFiles(File(dir, "loudness")).readOne(entry)?.asList().orEmpty()

    /** Session sound no entry lists: entries for the sessions that are gone, and the pieces an earlier copy didn't have yet. */
    private fun pieces(dir: File, list: List<Recording>, gone: Deleted): List<Recording> {
        // (a silent piece that was let go is not sound that got lost)
        val listed = list.flatMap { r -> r.audioSegments().map { it.name } + r.silence?.files.orEmpty() }.toSet()
        val found = File(dir, "sessions").listFiles().orEmpty().filter { isSound(it) && it.name !in listed }
        return found.groupBy { piece(it.name).first }.mapNotNull { (id, files) ->
            if (id in gone.entries) return@mapNotNull null
            val have = list.firstOrNull { it.file == id }
            if (have != null && (have.live || !have.session)) return@mapNotNull null
            // it has its new sound, which is all of it: an old piece still here isn't more of the session
            if (have != null && have.segments.any { Swapper.isSwapName(it.name) }) return@mapNotNull null
            val last = have?.segments?.maxOfOrNull { piece(it.name).second } ?: -1
            var at = have?.segments?.maxOfOrNull { it.endMs } ?: 0L
            val segments = ArrayList<AudioSeg>()
            for (f in files.sortedBy { piece(it.name).second }) {
                if (piece(f.name).second <= last) continue
                val ms = lengthOf(f) ?: continue
                segments += AudioSeg(f.name, at, at + ms)
                at += ms
            }
            if (segments.isEmpty()) return@mapNotNull null
            if (have != null) return@mapNotNull have.copy(segments = segments, clips = emptyList(), envelope = emptyList(), obs = emptyList(), rebuilt = true)
            val envelope = loudnessOf(dir, id)
            val started = sessionDate(id) ?: (files.minOf { it.lastModified() } - (segments.first().endMs))
            if (id.startsWith("session-"))
                Recording(id, started, durationMs = maxOf(at, envelope.size * 100L), segments = segments, envelope = envelope, session = true, rebuilt = true)
            else Recording(id, started, durationMs = at, audioFile = segments.first().name, envelope = envelope, rebuilt = true)
        }
    }

    /** Clips' own copies: given back to their clip, or a clip made for them. */
    private fun own(dir: File, list: List<Recording>, gone: Deleted, envelopeOf: (File) -> FloatArray?, log: RescueLog,
                    used: HashSet<LogClip>, starts: Map<String, Long>): List<Recording> {
        val folder = File(dir, "clipaudio")
        val had = list.flatMap { r -> r.clips.map { it.ownFile } }.toSet()
        val renamed = list.flatMap { r -> r.clips.map { it.was } }.toSet()
        // sound files whose place is a guess: each stands for one of the log's clips
        val guesses = ArrayList<OwnName>()
        val byClip = folder.listFiles().orEmpty().mapNotNull { f -> ownName(f.name)?.let { it to f } }
            .filter { it.first.clip !in gone.clips && it.first.entry !in gone.entries && it.second.length() > 0 }
            .filter { it.second.name !in had && it.first.clip !in renamed }
            .groupBy { it.first.clip }
        var out = list
        for ((id, files) in byClip) {
            val entry = out.firstOrNull { r -> r.clips.any { it.id == id } }
            val clip = entry?.clips?.firstOrNull { it.id == id }
            if (clip != null && clip.ownFile.isNotEmpty() && File(folder, clip.ownFile).exists()) continue
            val (name, file, length) = files.sortedByDescending { it.first.at }
                .firstNotNullOfOrNull { (n, f) -> lengthOf(f)?.let { Triple(n, f, it) } } ?: continue
            if (clip != null) {
                val from = maxOf(0, clip.startMs - minOf(SPARE, maxOf(0, length - clip.lengthMs)))
                val with = clip.copy(ownFile = file.name, ownFromMs = from, ownToMs = from + length, rebuilt = true)
                out = out.map { r -> if (r.file == entry.file) r.copy(clips = r.clips.map { if (it.id == id) with else it }) else r }
                continue
            }
            val old = out.firstOrNull { it.file == name.entry }
            val dated = old?.startedAt ?: sessionDate(name.entry) ?: startOf(name.entry, starts)
            val started = dated ?: (name.at - length)
            val envelope = old?.envelope?.takeIf { it.isNotEmpty() } ?: loudnessOf(dir, name.entry)
            // the log's clip that ended as this file was cut, if its length fits: at most 10 s more on either side
            val hit = log.clips.filter { c ->
                c !in used && c.session == name.entry && name.at - c.endedAt in -2000..15_000 &&
                    (c.lengthMs == null || length in (c.lengthMs - 3000)..(c.lengthMs + 2 * SPARE + 3000))
            }.minByOrNull { kotlin.math.abs(name.at - it.endedAt) }
            // else found by its loudness, which is slower
            val found = if (hit != null || envelope.isEmpty()) null else envelopeOf(file)?.let { match(envelope, it) }
            // else by when it was cut, which is as the clip was made unless it was trimmed later
            val cut = name.at - started
            val long = maxOf(old?.durationMs ?: 0, envelope.size * 100L)
            val from = hit?.let { maxOf(0, it.startMs - SPARE) } ?: found?.let { it * 100L }
                ?: if (cut >= 0 && (long == 0L || cut <= long + 600_000)) maxOf(0, (if (long > 0) minOf(cut, long) else cut) - length) else 0
            val lead = if (length > SPARE + 1000 && !(found != null && from == 0L)) SPARE else 0
            val start = hit?.startMs ?: (from + lead)
            val end = hit?.lengthMs?.let { minOf(start + it, from + length) }?.takeIf { it > start } ?: maxOf(start + 1000, from + length)
            val placed = hit != null || found != null
            val made = Clip(id, start, end, createdAt = name.at, ownFile = file.name, ownFromMs = from, ownToMs = from + length,
                rebuilt = true, unplaced = !placed, guessed = GUESS)
            if (hit != null) used += hit else if (!placed) guesses += name
            AppLog.i("rescue", "Clip $id made again from its sound, ${if (hit != null) "placed by the log" else if (placed) "found in the session by its loudness" else "its place in the session estimated"}.")
            out = if (old == null) out + Recording(name.entry, started, durationMs = from + length, clips = listOf(made),
                session = name.entry.startsWith("session-"), envelope = envelope, rebuilt = true, startGuessed = dated == null)
            else out.map { r -> if (r.file != old.file) r else r.copy(clips = (r.clips + made).sortedBy { it.startMs },
                durationMs = if (r.rebuilt) maxOf(r.durationMs, from + length) else r.durationMs) }
        }
        // a file of an unknown place was likely cut again after a trim: it is one of the log's earlier clips, not another
        for (g in guesses.sortedBy { it.at }) log.clips.filter { it !in used && it.session == g.entry && it.endedAt <= g.at + 15_000 }
            .maxByOrNull { it.endedAt }?.let { used += it }
        return out.sortedByDescending { it.startedAt }
    }

    /** The clip that was running when the app went. */
    private fun running(dir: File, list: List<Recording>, gone: Deleted): List<Recording> {
        val c = runCatching { runningClipFrom(File(dir, "running-clip.json").readText()) }.getOrNull() ?: return list
        if (c.session in gone.entries) return list
        return list.map { r ->
            if (r.file != c.session || r.live) return@map r
            val near = r.clips.firstOrNull { kotlin.math.abs(it.startMs - c.startMs) <= 15_000 }
            if (near == null) r.copy(clips = (r.clips + Clip(ClipStore.newId(), c.startMs, maxOf(c.startMs + 1000, r.durationMs),
                name = c.name, number = c.number, recovered = true)).sortedBy { it.startMs })
            else r.copy(clips = r.clips.map {
                if (it === near && "number" in it.guessed && it.number == 0) it.copy(name = c.name, number = c.number, guessed = it.guessed - "sound") else it
            })
        }
    }

    /** Fills from [hints] what is still guessed, and brings back this phone's own clips of which no sound file is left. */
    fun apply(dir: File, list: List<Recording>, hints: List<Hint>, gone: Deleted, starts: Map<String, Long> = emptyMap()): List<Recording> {
        val sessions = File(dir, "sessions")
        var out = list
        fun covered(r: Recording, from: Long, to: Long) = ClipCopy.covered(r.audioSegments(), from, to) { File(sessions, it).isFile }
        fun put(entry: String, clip: Clip, replacing: String = clip.id) {
            out = out.map { r -> if (r.file != entry) r else r.copy(clips = (r.clips.filter { it.id != replacing && it.id != clip.id } + clip).sortedBy { it.startMs }) }
        }
        /** Where [h] would be in [r], and how near the clock can be trusted to have it; null when it isn't of [r]. */
        fun placeIn(r: Recording, h: Hint): Pair<Long, Long>? {
            val exact = if (r.session) r.fromObsFile(h.file, h.fromMs) else h.fromMs.takeIf { r.file == h.file }
            if (exact != null) return exact to 5000L
            return startOf(h.file, starts)?.takeIf { r.session }?.let { it + h.fromMs - r.startedAt to 15_000L }
        }
        data class Near(val r: Recording, val c: Clip, val at: Long, val off: Long)
        // the clips known only from the log that [fits] says [h] may be
        fun near(h: Hint, fits: (Clip, Long, Long, Long) -> Boolean): List<Near> = if (!h.obs || h.toMs <= h.fromMs) emptyList() else
            out.flatMap { r ->
                val (at, within) = placeIn(r, h) ?: return@flatMap emptyList()
                r.clips.filter { "id" in it.guessed && fits(it, at, h.toMs - h.fromMs, within) }.map { Near(r, it, at, kotlin.math.abs(it.startMs - at)) }
            }.sortedBy { it.off }
        // the one that began where [h] does, when one alone does
        fun likely(h: Hint): Near? {
            val near = near(h) { c, at, length, within -> kotlin.math.abs(c.startMs - at) <= within && kotlin.math.abs(c.lengthMs - length) <= 10_000 }
            return near.firstOrNull()?.takeIf { near.size == 1 || near[1].off - it.off >= 2000 }
        }
        // trimmed, or made longer, on the PC: one lies mostly inside the other
        fun inside(h: Hint) = near(h) { c, at, length, _ -> (minOf(c.endMs, at + length) - maxOf(c.startMs, at)) * 4 >= minOf(c.lengthMs, length) * 3 }
        // something of the person's is kept under its id: then the id stays
        val named by lazy { (studio(dir) + videos(dir)).map { it.clip }.toSet() }
        // the PC's clips found among the log's: its id to the clip's id here, and where the PC has it
        val joined = HashMap<String, Pair<String, Long>>()
        fun join(h: Hint, n: Near) {
            val c = if (n.c.id in named) n.c else n.c.copy(id = h.clip, was = n.c.id, guessed = n.c.guessed - "id").also { put(n.r.file, it, n.c.id) }
            joined[h.clip] = c.id to n.at
        }
        fun isHere(h: Hint) = out.any { r -> r.clips.any { it.id == h.clip || it.was == h.clip } }
        // what a weaker source has said already, in this pass: the better of them comes first and stands
        val settled = HashSet<String>()

        fun one(h: Hint) {
            if (h.clip in gone.clips) return
            val id = joined[h.clip]?.first ?: h.clip
            var r = out.firstOrNull { x -> x.clips.any { it.id == id || it.was == id } }
            var c = r?.clips?.firstOrNull { it.id == id || it.was == id }
            if (c == null) {
                if (h.file in gone.entries) return
                val timed = h.toMs > h.fromMs
                if (!h.obs) {
                    // a project's own session times, where the session's sound holds them
                    r = out.firstOrNull { it.file == h.file && !it.live && covered(it, h.fromMs, h.toMs) } ?: return
                } else {
                    if (!h.own || !timed) return
                    r = out.firstOrNull { it.session && !it.live && it.fromObsFile(h.file, h.fromMs) != null }
                        ?: startOf(h.file, starts)?.let { begun -> out.firstOrNull {
                            val at = begun + h.fromMs - it.startedAt
                            it.session && !it.live && at >= 0 && covered(it, at, at + h.toMs - h.fromMs)
                        } }
                        ?: out.firstOrNull { it.file == h.file }
                    if (r == null) {
                        val begun = startOf(h.file, starts)
                        val seen = begun ?: (hints.filter { it.file == h.file && it.at > 0 }.map { it.at } +
                            listOf("sessions", "clipaudio").flatMap { File(dir, it).listFiles().orEmpty().map { f -> f.lastModified() } }).minOrNull() ?: 0
                        r = Recording(h.file, seen, durationMs = h.toMs, rebuilt = true, startGuessed = begun == null)
                        out = out + r!!
                    }
                    if (r!!.live) return
                }
                val entry = r!!
                var made = Clip(h.clip, 0, 0, createdAt = entry.startedAt, rebuilt = true, guessed = GUESS)
                if (h.obs) {
                    // times in the entry: exact from its OBS stretches, else by the clock
                    val at = if (!entry.session) h.fromMs else entry.fromObsFile(h.file, h.fromMs)
                        ?: maxOf(0, (startOf(h.file, starts) ?: entry.startedAt) + h.fromMs - entry.startedAt)
                    made = made.copy(startMs = at, endMs = at + h.toMs - h.fromMs, createdAt = entry.startedAt + at)
                }
                c = made
            }
            var next: Clip = c ?: return
            if (next.guessed.isEmpty() && !next.unplaced) return
            val entry = r ?: return
            // where the source's time for it is in this entry: by the recording's stretches, else by when the recording began
            val exact: Long? = if (!h.obs || h.toMs <= h.fromMs) null else if (!entry.session) h.fromMs.takeIf { entry.file == h.file }
                else entry.fromObsFile(h.file, h.fromMs) ?: startOf(h.file, starts)?.let { it + h.fromMs - entry.startedAt }
                    ?.takeIf { it >= 0 && covered(entry, it, it + h.toMs - h.fromMs) }
            val marks = next.guessed.toMutableSet()
            var heard = false
            fun open(field: String) = field in marks && (h.strong || "${next.id} $field" !in settled)
            // what is taken from the PC is settled; from anything else it stays a guess
            fun took(field: String) { heard = true; if (h.strong) marks -= field else settled += "${next.id} $field" }
            // (an empty title or no tags never wipe what there is, nor settle it)
            if (open("note") && h.note != null && (h.note.isNotBlank() || next.note.isBlank())) {
                next = next.copy(note = h.note); if (h.note.isNotBlank() || h.strong) took("note")
            }
            if (open("tags") && h.tags != null && (h.tags.isNotEmpty() || next.tags.isEmpty())) {
                next = next.copy(tags = h.tags); if (h.tags.isNotEmpty() || h.strong) took("tags")
            }
            if (open("number") && h.number != null) { next = next.copy(number = h.number); took("number") }
            if (open("name") && h.name != null) { next = next.copy(name = h.name); took("name") }
            var span: ObsSpan? = null
            if (open("times") && h.toMs > h.fromMs) {
                val length = h.toMs - h.fromMs
                val own = next.ownToMs - next.ownFromMs
                val lead = minOf(SPARE, maxOf(0, own - length))
                // the PC's time through the recording's stretches, where the clip has a place in the session
                val mapped = if (h.strong && entry.session && !next.fromOwn) entry.fromObsFile(h.file, h.fromMs) else null
                val logged = next.was.isNotEmpty() || "id" in marks
                // a project's times with the same length are the same trim, and finer than the PC's as mapped here
                val asIs = h.strong && "exact" in marks && kotlin.math.abs(length - next.lengthMs) <= 500
                // an estimated place gives way to the source's time, also where the clip has a sound file of its own
                val timed = exact?.takeIf { next.unplaced || !entry.session }
                val start = if (asIs) next.startMs else if (!h.obs) h.fromMs
                    else mapped ?: timed ?: joined[h.clip]?.second?.takeIf { logged } ?: if (next.ownFile.isNotEmpty()) next.ownFromMs + lead else next.startMs
                val shift = start - h.fromMs
                if (!asIs && timed != null && next.ownFile.isNotEmpty())
                    next = next.copy(ownFromMs = maxOf(0, start - lead), ownToMs = maxOf(0, start - lead) + own, timed = true)
                if (!asIs) next = next.copy(startMs = start, endMs = start + length,
                    skips = h.skips.map { Skip(it.fromMs + shift, it.toMs + shift) })
                if (!h.obs) {
                    val from = maxOf(0, start - lead)
                    next = next.copy(unplaced = !covered(entry, start, start + length),
                        ownFromMs = if (next.ownFile.isEmpty()) 0 else from, ownToMs = if (next.ownFile.isEmpty()) 0 else from + own)
                    marks += "exact"
                } else if (!next.fromOwn && next.ownFile.isNotEmpty() && entry.session && entry.obs.none { it.file == h.file }) {
                    // the clip is found in the session, and this says where it is in the recording: that places the recording
                    val from = maxOf(0, shift)
                    val to = maxOf(entry.durationMs, next.endMs)
                    if (entry.obs.none { it.fromMs < to && it.toMs > from }) span = ObsSpan(h.file, from, to, maxOf(0, -shift))
                }
                took("times")
                if (h.strong) marks -= "exact"
            } else if (movable(next) && exact != null && (h.strong || !next.timed && "${next.id} place" !in settled) &&
                kotlin.math.abs(h.toMs - h.fromMs - next.lengthMs) <= 500) {
                // the same trim, only estimated: it and its sound move to where the source has it
                next = shifted(next, exact - next.startMs).copy(timed = true)
                settled += "${next.id} place"
            }
            if (heard) marks -= "sound"
            next = next.copy(createdAt = if (next.rebuilt && next.startMs != c.startMs && "id" !in next.guessed) entry.startedAt + next.startMs else next.createdAt)
            next = next.copy(guessed = if (marks.all { it == "favourite" }) emptyList() else MARKS.filter { it in marks })
            put(entry.file, next)
            span?.let { s -> out = out.map { if (it.file == entry.file) it.copy(obs = it.obs + s) else it } }
        }

        // first the clips that are here by their ids: they also say where the recordings lie in the sessions
        val (here, others) = hints.sortedByDescending { it.own }.partition(::isHere)
        here.forEach(::one)
        fun unmatched(h: Hint) = h.clip !in gone.clips && h.clip !in joined && !isHere(h)
        for (h in others) if (unmatched(h)) likely(h)?.let { join(h, it) }
        // then this phone's own clips that are left, one and one only: two that fit the same clip are two different clips
        val left = others.filter { it.own && unmatched(it) }.distinctBy { it.clip }.map { it to inside(it) }
        for ((h, fits) in left) {
            val n = fits.singleOrNull() ?: continue
            if (left.count { (_, theirs) -> theirs.any { it.c.id == n.c.id } } == 1) join(h, n)
        }
        others.forEach(::one)
        return if (out == list) list else out.sortedByDescending { it.startedAt }
    }

    /** Every file in the folders the app clears up that [list] has no use for: a rescue leaves these be from then on. */
    fun unaccounted(dir: File, list: List<Recording>): Set<String> {
        val own = list.flatMap { r -> r.clips.map { it.ownFile } }.toSet()
        val repaired = list.flatMap { r -> r.clips.map { it.repairedFile } }.toSet()
        val audio = list.flatMap { r -> r.audioSegments().map { it.name } }.toSet()
        val loudness = LoudnessFiles(File(dir, "loudness"))
        val values = list.map { loudness.fileOf(it.file).name }.toSet()
        val ids = list.flatMap { r -> r.clips.map { it.id } }.toSet()
        fun rest(folder: String, used: (File) -> Boolean) = File(dir, folder).listFiles().orEmpty().filter { it.isFile && !used(it) }.map { "$folder/${it.name}" }
        return (rest("clipaudio") { it.name in own } + rest("repaired") { it.name.removeSuffix(".env") in repaired } +
            rest("sessions") { it.name in audio } + rest("loudness") { it.name in values } +
            rest("studio") { f -> ((read(f) as? JsonObject)?.str("key")?.split('|')?.getOrNull(1)) in ids }).toSet()
    }
}
