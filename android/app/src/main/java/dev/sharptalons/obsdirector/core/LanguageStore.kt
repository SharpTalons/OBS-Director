package dev.sharptalons.obsdirector.core

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream

/**
 * The language downloads for second captions, each at the person's word, one after another: into filesDir/translate-models,
 * a folder per direction ("en-fr"). Carried on after a break, checked before and after unpacking, and given their names
 * only when whole. What was asked for and not finished is carried on at the next start.
 */
@android.annotation.SuppressLint("StaticFieldLeak")
object LanguageStore {
    /** One direction: [got] of [bytes] while it comes (queued: 0 and [coming]); [why] it didn't; [size] it takes when ready. */
    data class Direction(val ready: Boolean = false, val coming: Boolean = false, val got: Long = 0, val why: String? = null,
                         val mobile: Boolean = false, val damaged: Boolean = false, val size: Long = 0)

    private val state = MutableStateFlow<Map<String, Direction>>(emptyMap())
    val all: StateFlow<Map<String, Direction>> get() = state

    private var root: File? = null
    private var store: SharedPreferences? = null
    private var net: CaptionModel.Net = CaptionModel.PhoneNet
    private val runs = java.util.concurrent.ConcurrentHashMap<String, Int>()
    /** deletes what was removed, beside any download */
    private val remover = Executors.newSingleThreadExecutor { r -> Thread(r, "languages-remove").apply { isDaemon = true } }
    private val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "languages-download").apply { isDaemon = true } }

    fun init(context: Context) {
        root = File(context.filesDir, "translate-models")
        store = context.getSharedPreferences("translate", Context.MODE_PRIVATE)
        state.value = emptyMap()
        // off the main thread: folders are listed
        thread.execute {
            // (what a remove didn't finish)
            root?.listFiles().orEmpty().filter { ".gone" in it.name }.forEach { it.deleteRecursively() }
            val found = scan()
            state.update { found + it }
            wanted().toList().forEach { start(it, store?.getBoolean("any:$it", false) == true) }
        }
    }

    /** what is whole on this phone */
    private fun scan(): Map<String, Direction> =
        root?.list().orEmpty().filter { Languages.has(it) && there(it) }.associateWith(::whole)

    private fun whole(direction: String) = Direction(ready = true, size = folder(direction).listFiles().orEmpty().sumOf { it.length() })

    /** for tests: a computer in place of the phone */
    internal fun forTests(folder: File, prefs: SharedPreferences?, network: CaptionModel.Net = CaptionModel.PhoneNet) {
        settle()
        root = folder
        store = prefs
        net = network
        runs.clear()
        state.value = scan()
    }

    /** for tests: what has been asked of the download's thread is done */
    internal fun settle() {
        thread.submit {}.get()
        remover.submit {}.get()
    }

    fun folder(direction: String): File = File(root, direction)
    private fun there(direction: String) = Languages.files(direction).all { File(folder(direction), it.name).length() == it.unpacked }
    fun state(direction: String): Direction = state.value[direction] ?: Direction()
    fun ready(direction: String) = state(direction).ready

    /** what a direction downloads */
    fun bytes(direction: String) = Languages.files(direction).sumOf { it.bytes }

    private fun wanted(): Set<String> = store?.getStringSet("wanted", emptySet()).orEmpty()
    private fun want(direction: String, yes: Boolean, anyNetwork: Boolean = false) {
        store?.edit {
            putStringSet("wanted", if (yes) wanted() + direction else wanted() - direction)
            if (yes) putBoolean("any:$direction", anyNetwork) else remove("any:$direction")
        }
    }

    private fun set(direction: String, to: Direction) = state.update { it + (direction to to) }

    /** The notification: how far all that is coming is, together. */
    private fun tell() {
        val coming = state.value.filterValues { it.coming }
        CaptionModel.languagesAt(if (coming.isEmpty()) null
            else (coming.values.sumOf { it.got } * 100 / coming.keys.sumOf { bytes(it) }.coerceAtLeast(1)).toInt().coerceIn(0, 99))
    }

    /** [anyNetwork]: the person's word for mobile data, for this download only. */
    @Synchronized
    fun download(directions: List<String>, anyNetwork: Boolean = false) = directions.forEach { start(it, anyNetwork) }

    @Synchronized
    private fun start(direction: String, anyNetwork: Boolean) {
        if (root == null || !Languages.has(direction) || state(direction).coming || ready(direction)) return
        want(direction, true, anyNetwork)
        val mine = (runs[direction] ?: 0) + 1
        runs[direction] = mine
        set(direction, Direction(coming = true))
        tell()
        thread.execute {
            val failed = if (mine != runs[direction]) null else runCatching { fetch(direction, mine, anyNetwork) }.exceptionOrNull()
            synchronized(this) {
                if (mine != runs[direction]) return@synchronized
                store?.edit { remove("any:$direction") }
                if (failed == null) { want(direction, false); set(direction, whole(direction)) }
                else {
                    AppLog.w("captions", "The $direction download stopped: ${failed.message}")
                    val damaged = failed is CaptionModel.Damaged
                    // damaged: not fetched again until the person says
                    if (damaged) want(direction, false)
                    set(direction, Direction(why = if (failed is CaptionModel.Why) failed.message else CaptionModel.reason(net.online()),
                        mobile = failed is CaptionModel.Mobile, damaged = damaged))
                }
                tell()
                CaptionMaker.look()
            }
        }
    }

    private fun fetch(direction: String, mine: Int, anyNetwork: Boolean) {
        if (there(direction)) return
        val folder = folder(direction).apply { mkdirs() }
        val files = Languages.files(direction)
        val need = files.filter { File(folder, it.name).length() != it.unpacked }.sumOf { it.bytes + it.unpacked }
        if (folder.usableSpace < need + 50_000_000) throw CaptionModel.Why("Not enough room: ${size(need)} is needed")
        var before = 0L
        for (f in files) {
            val whole = File(folder, f.name)
            if (whole.length() != f.unpacked) {
                val packed = File(folder, "${f.name}.gz")
                val part = File(folder, "${f.name}.gz.part")
                if (packed.length() != f.bytes) {
                    CaptionModel.fetch(CaptionModel.Part(packed.name, f.url, f.bytes, f.sha256), part, packed,
                        open = { url, from -> CaptionModel.open(url, from, anyNetwork, net) },
                        go = {
                            (mine == runs[direction] && (anyNetwork || net.unmetered())).also {
                                if (!it && mine == runs[direction]) throw CaptionModel.Mobile()
                            }
                        }) { got -> progress(direction, mine, before + got) }
                }
                unpack(packed, whole, f)
            }
            before += f.bytes
            progress(direction, mine, before)
        }
    }

    private fun progress(direction: String, mine: Int, got: Long) = synchronized(this) {
        val now = state(direction)
        // a step at least a hundredth of the whole: the pages don't redraw for every read
        if (mine == runs[direction] && (got - now.got >= bytes(direction) / 100 || got >= bytes(direction))) {
            set(direction, Direction(coming = true, got = got))
            tell()
        }
    }

    private fun unpack(packed: File, whole: File, f: Languages.File) {
        val out = File(whole.path + ".tmp")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            GZIPInputStream(packed.inputStream()).use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n); o.write(buf, 0, n) }
                    o.fd.sync()
                }
            }
        } catch (e: java.util.zip.ZipException) {
            out.delete(); packed.delete()
            throw CaptionModel.Damaged()
        }
        if (out.length() != f.unpacked || digest.digest().joinToString("") { "%02x".format(it) } != f.unpackedSha256) {
            out.delete(); packed.delete()
            throw CaptionModel.Damaged()
        }
        SafeWrite.replace(out, whole)
        packed.delete()
    }

    /** Cancel: what had come of it goes too. */
    @Synchronized
    fun cancel(directions: List<String>) {
        directions.filterNot(::ready).forEach { d ->
            runs[d] = (runs[d] ?: 0) + 1
            want(d, false)
            state.update { it - d }
            // after the download has let go of the files
            thread.execute { folder(d).deleteRecursively() }
        }
        tell()
    }

    /** Remove: gives the bytes freed. The rows change at once; the files are deleted off this thread. */
    @Synchronized
    fun remove(directions: List<String>): Long {
        val freed = directions.sumOf { state(it).size }
        directions.forEach { d ->
            val mine = (runs[d] ?: 0) + 1
            runs[d] = mine
            want(d, false)
            state.update { it - d }
            // out of the way by name, so a Download straight after doesn't find them
            val gone = File(root, "$d.gone$mine-${System.nanoTime()}")
            if (folder(d).renameTo(gone)) remover.execute { gone.deleteRecursively() }
            // and whatever a download still writing there leaves (a later Download is queued after this)
            thread.execute { folder(d).deleteRecursively() }
        }
        tell()
        CaptionMaker.look()
        return freed
    }

    /** A model that wouldn't load: its damaged files go, so the download is offered again. True when something was. */
    internal fun check(direction: String): Boolean {
        val bad = Languages.files(direction).filter { f ->
            val file = File(folder(direction), f.name)
            file.length() != f.unpacked || file.inputStream().use { input ->
                val digest = MessageDigest.getInstance("SHA-256")
                val buf = ByteArray(64 * 1024)
                while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
                digest.digest().joinToString("") { "%02x".format(it) } != f.unpackedSha256
            }
        }
        if (bad.isEmpty()) return false
        synchronized(this) {
            bad.forEach { File(folder(direction), it.name).delete() }
            val name = Languages.name(direction.removePrefix("en-").removeSuffix("-en"))
            set(direction, Direction(why = "The $name files were damaged. Tap Try again to download them again.", damaged = true))
        }
        return true
    }

    /** "51 MB" */
    fun size(bytes: Long): String = "${maxOf(1, (bytes + 500_000) / 1_000_000)} MB"

    // ------------------------------------------------------------- by language, as the pages show them

    /** the directions that are a language's own: from English into it, and out of it into English */
    fun own(code: String): List<String> = listOf("en-$code", "$code-en").filter(Languages::has)

    /** what Download on [code]'s row fetches: from English into it, and [spoken]'s way to English when captions are in that */
    fun toFetch(code: String, spoken: String): List<String> {
        val source = Languages.sourceCode(spoken)
        return listOfNotNull("en-$code", "$source-en".takeIf { spoken != "en" && spoken != "auto" && source != code }).filter(Languages::has)
    }

    /** "French, Polish · 51 MB on this phone" */
    fun summary(of: Map<String, Direction>): String {
        val here = Languages.targets.filter { l -> own(l.code).any { of[it]?.ready == true } }
        if (here.isEmpty()) return "None on this phone yet"
        val bytes = here.sumOf { l -> own(l.code).sumOf { of[it]?.size ?: 0L } }
        return "${here.joinToString { it.name }} · ${size(bytes)} on this phone"
    }
}
