package dev.sharptalons.obsdirector.core

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.edit
import dev.sharptalons.obsdirector.service.CaptionService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * The downloads captions need, each at the person's word: British English (the English-only listening model and the one
 * that finds speech), and the other languages, asked for later in Settings. Carried on after a break from where they
 * stopped, checked before use, kept in filesDir/captions-model (the app backs up nothing).
 */
@android.annotation.SuppressLint("StaticFieldLeak")
object CaptionModel {
    data class Part(val name: String, val url: String, val bytes: Long, val sha256: String)

    private const val WHISPER = "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/"

    private val speechFinder = Part("ggml-silero-v5.1.2.bin",
        "https://huggingface.co/ggml-org/whisper-vad/resolve/9ffd54a1e1ee413ddf265af9913beaf518d1639b/ggml-silero-v5.1.2.bin",
        885_098, "29940d98d42b91fbd05ce489f3ecf7c72f0a42f027e4875919a28fb4c04ea2cf")

    /** what a download is said to take */
    const val SIZE = "490 MB"

    /**
     * [percent] while it comes; [why] it didn't; [mobile]: it waits for Wi-Fi, or the person's word to use mobile data;
     * [damaged]: what came or was kept isn't right, and only the person starts it again
     */
    data class State(val ready: Boolean = false, val percent: Int? = null, val why: String? = null, val mobile: Boolean = false,
                     val damaged: Boolean = false)

    const val DAMAGED_DOWNLOAD = "The download arrived damaged"
    const val DAMAGED_FILE = "The captions model was damaged"

    /** The network as the download sees it; a test gives its own. */
    internal interface Net {
        fun online(): Boolean
        fun unmetered(): Boolean
        fun connect(url: URL): HttpURLConnection
    }

    /** One download: the model first, then what finds speech (which both have, and is fetched once). */
    class Pack internal constructor(internal val key: String, val parts: List<Part>) {
        internal val state = MutableStateFlow(State())
        val now: StateFlow<State> get() = state
        @Volatile internal var run = 0
        val bytes = parts.sumOf { it.bytes }
        fun file(i: Int): File = File(dir, parts[i].name)
        /** checked whole before each got its name, so its size is enough here */
        internal fun there() = parts.indices.all { file(it).length() == parts[it].bytes }
        fun download(anyNetwork: Boolean = false) = start(this, anyNetwork)
        /** Cancel: what had come goes too. */
        fun cancel() = stop(this)
        fun remove() = delete(this)
    }

    val british = Pack("download", listOf(Part("ggml-small.en.bin", WHISPER + "ggml-small.en.bin", 487_614_201,
        "c6138d6d58ecc8322097e0f987c32f1be8bb0a18532a3f88f734d1bbf9c41e5d"), speechFinder))
    val other = Pack("download.other", listOf(Part("ggml-small.bin", WHISPER + "ggml-small.bin", 487_601_967,
        "1be3a9b2063867b937e64e2ec7483364a79917e157fa98c5d94b5c1fffea987b"), speechFinder))
    private val packs get() = listOf(british, other)

    /** the main download's state */
    val now: StateFlow<State> get() = british.now

    fun packFor(language: String): Pack = if (language == "en") british else other
    fun stateFor(language: String): State = packFor(language).state.value

    /** a phone with under 4 GB in all (a "4 GB" one says a little less than that, so the line is below it) */
    fun slow(totalMem: Long): Boolean = totalMem in 1 until 3_500_000_000L

    private var dir: File? = null
    // the application context, which lives as long as the app: not a leak
    @android.annotation.SuppressLint("StaticFieldLeak")
    private var app: Context? = null
    private val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "captions-download").apply { isDaemon = true } }

    private var store: SharedPreferences? = null
    private var net: Net = PhoneNet
    /** told what is coming, for the notification */
    private var notify: (Int?) -> Unit = {}
    /** whether there is any point in downloading; asked on the download's thread */
    private var canRun: () -> Boolean = { CaptionNative.load() }

    fun init(context: Context) {
        val c = context.applicationContext
        app = c
        dir = File(context.filesDir, "captions-model")
        store = context.getSharedPreferences("captions", Context.MODE_PRIVATE)
        notify = { CaptionService.working(c, it) }
        resume(packs)
        // another language was chosen, and its download isn't here (nor coming): back to British English
        if (!other.state.value.ready && !other.state.value.damaged && CaptionSettings.language.value != "en") CaptionSettings.set(language = "en")
    }

    /** At start: what is here; what was asked for and not finished is carried on, but never what arrived or became damaged. */
    internal fun resume(of: List<Pack>) {
        val p = store ?: return
        for (pack in of) {
            val damaged = p.getString(pack.key + ".damaged", null)
            pack.state.value = if (damaged != null && !pack.there()) State(why = damaged, damaged = true) else State(ready = pack.there())
            if (!pack.state.value.ready && !pack.state.value.damaged && p.getBoolean(pack.key, false))
                start(pack, p.getBoolean(pack.key + ".anyNetwork", false))
        }
    }

    /** for tests: a computer in place of the phone */
    internal fun forTests(folder: File, prefs: SharedPreferences?, network: Net = PhoneNet, runs: () -> Boolean = { true }) {
        dir = folder
        store = prefs
        net = network
        canRun = runs
        notify = {}
        languages = null
        for (pack in packs) { pack.run++; pack.state.value = State(ready = pack.there()) }
    }

    /** for tests: what has been asked of the download's thread is done */
    internal fun settle() = thread.submit {}.get()

    /** how far the language downloads are, which share the notification */
    private var languages: Int? = null

    /** The one notification for whatever is coming. */
    @Synchronized
    private fun tell() = notify((packs.mapNotNull { it.state.value.percent } + listOfNotNull(languages)).maxOrNull())

    @Synchronized
    internal fun languagesAt(percent: Int?) {
        if (percent == languages) return
        languages = percent
        tell()
    }

    /**
     * After a model wouldn't load, or took the app down: are [pack]'s files still what was downloaded? A damaged one goes,
     * and the download is offered again. True when something was damaged. Reads it all: not on the main thread.
     */
    internal fun check(pack: Pack): Boolean {
        val bad = pack.parts.filter { p -> File(dir, p.name).let { it.length() != p.bytes || sha256(it) != p.sha256 } }
        if (bad.isEmpty()) return false
        synchronized(this) {
            bad.forEach { AppLog.w("captions", "${it.name} is damaged: deleted."); File(dir, it.name).delete() }
            // what finds speech is in both downloads
            for (other in listOf(pack) + packs.filter { it !== pack && it.state.value.ready && it.parts.any(bad::contains) }) {
                other.state.value = State(why = DAMAGED_FILE, damaged = true)
                store?.edit { putBoolean(other.key, false); putString(other.key + ".damaged", DAMAGED_FILE) }
            }
        }
        CaptionMaker.look()
        return true
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        runCatching {
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
            }
        }.onFailure { return "" }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @Synchronized
    internal fun start(pack: Pack, anyNetwork: Boolean) {
        if (dir == null || pack.state.value.percent != null) return
        if (pack.there()) { pack.state.value = State(ready = true); return }
        // the word to use mobile data is this download's own
        store?.edit { putBoolean(pack.key, true); putBoolean(pack.key + ".anyNetwork", anyNetwork); remove(pack.key + ".damaged") }
        val mine = ++pack.run
        pack.state.value = State(percent = 0)
        tell()
        thread.execute {
            // no half a gigabyte for a phone that can't use it
            val failed = runCatching { if (!canRun()) throw Why(CaptionNative.CANT_RUN); fetchAll(pack, mine, anyNetwork) }.exceptionOrNull()
            synchronized(this) {
                if (mine != pack.run) return@synchronized
                // over, one way or another: mobile data is asked about afresh
                store?.edit { remove(pack.key + ".anyNetwork") }
                if (failed == null) {
                    store?.edit { putBoolean(pack.key, false) }
                    pack.state.value = State(ready = true)
                } else {
                    AppLog.w("captions", "The captions download stopped: ${failed.message}")
                    val damaged = failed is Damaged
                    // damaged (or no use here): not fetched again until the person says
                    if (damaged || failed.message == CaptionNative.CANT_RUN) store?.edit { putBoolean(pack.key, false) }
                    if (damaged) store?.edit { putString(pack.key + ".damaged", DAMAGED_DOWNLOAD) }
                    pack.state.value = State(why = if (failed is Why) failed.message else reason(net.online()),
                        mobile = failed is Mobile, damaged = damaged)
                }
                tell()
                CaptionMaker.look()
            }
        }
    }

    @Synchronized
    private fun stop(pack: Pack) {
        pack.run++
        store?.edit { putBoolean(pack.key, false); remove(pack.key + ".anyNetwork"); remove(pack.key + ".damaged") }
        pack.state.value = State(ready = pack.there())
        tell()
        // after the download has let go of the files
        thread.execute { pack.parts.forEach { File(dir, it.name + ".part").delete() } }
        CaptionMaker.look()
    }

    /** Remove: the model goes from this phone; what finds speech stays while the other download needs it. */
    private fun delete(pack: Pack) {
        stop(pack)
        pack.state.value = State()
        if (pack === other && CaptionSettings.language.value != "en") CaptionSettings.set(language = "en")
        thread.execute {
            val kept = packs.filter { it !== pack && (it.state.value.ready || it.state.value.percent != null) }.flatMap { it.parts }.toSet()
            pack.parts.filter { it !in kept }.forEach { File(dir, it.name).delete() }
            pack.state.value = State(ready = pack.there())
            CaptionMaker.look()
        }
    }

    /** A reason in words for the person. */
    internal open class Why(message: String) : Exception(message)
    internal class Mobile : Why("Not on Wi-Fi")
    internal class Damaged : Why(DAMAGED_DOWNLOAD)

    internal fun reason(online: Boolean) = if (online) "The connection was lost" else "No internet"

    internal fun noRoom() = "Not enough room: $SIZE is needed"

    internal object PhoneNet : Net {
        private fun now() = app?.getSystemService(ConnectivityManager::class.java)?.let { m -> m.getNetworkCapabilities(m.activeNetwork) }
        override fun online() = now()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        override fun unmetered() = now()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
        override fun connect(url: URL) = url.openConnection() as HttpURLConnection
    }

    private fun fetchAll(pack: Pack, mine: Int, anyNetwork: Boolean) {
        val folder = dir!!.apply { mkdirs() }
        val had = { p: Part -> File(folder, p.name).takeIf { it.length() == p.bytes }?.length() ?: File(folder, p.name + ".part").length() }
        val need = pack.parts.sumOf { (it.bytes - had(it)).coerceAtLeast(0) }
        if (folder.usableSpace < need + 50_000_000) throw Why(noRoom())
        var before = 0L
        for (p in pack.parts) {
            val whole = File(folder, p.name)
            if (whole.length() != p.bytes) fetch(p, File(folder, p.name + ".part"), whole, open = { url, from -> open(url, from, anyNetwork) },
                go = { mine == pack.run && (anyNetwork || net.unmetered()).also { if (!it && mine == pack.run) throw Mobile() } }) { got ->
                val percent = ((before + got) * 100 / pack.bytes).toInt().coerceIn(0, 99)
                synchronized(this) {
                    if (mine == pack.run && percent != pack.state.value.percent) {
                        pack.state.value = State(percent = percent)
                        tell()
                    }
                }
            }
            before += p.bytes
        }
    }

    internal fun open(url: String, from: Long, anyNetwork: Boolean, net: Net = this.net): HttpURLConnection {
        if (!net.online()) throw Why("No internet")
        if (!anyNetwork && !net.unmetered()) throw Mobile()
        var at = URL(url)
        repeat(6) {
            if (at.protocol != "https") throw Why("The download didn't start")
            val c = net.connect(at)
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "OBS-Director")
            if (from > 0) c.setRequestProperty("Range", "bytes=$from-")
            if (c.responseCode !in 300..399) return c
            at = URL(at, c.getHeaderField("Location") ?: throw Why("The download didn't start"))
            c.disconnect()
        }
        throw Why("The download didn't start")
    }

    /**
     * [p] into [part], from where it stopped before, then checked and given its name [whole]. Stops, keeping what came,
     * when [go] says so.
     */
    internal fun fetch(p: Part, part: File, whole: File, open: (String, Long) -> HttpURLConnection, go: () -> Boolean, got: (Long) -> Unit) {
        if (part.length() > p.bytes) part.delete()
        var have = part.length()
        if (have < p.bytes) {
            val c = open(p.url, have)
            try {
                val code = c.responseCode
                // the whole file again when the server doesn't carry on
                if (code == 200) have = 0 else if (code != 206 || have == 0L) throw Why("The download didn't work (error $code)")
                c.inputStream.use { input ->
                    FileOutputStream(part, have > 0).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (go()) {
                            val n = input.read(buf)
                            if (n < 0) break
                            have += n
                            if (have > p.bytes) break
                            out.write(buf, 0, n)
                            got(have)
                        }
                        out.fd.sync()
                    }
                }
            } finally {
                c.disconnect()
            }
        }
        if (!go()) throw Why("Stopped")
        if (have < p.bytes) throw java.io.IOException("ended early at $have of ${p.bytes}")
        val digest = MessageDigest.getInstance("SHA-256")
        part.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
        }
        if (part.length() != p.bytes || digest.digest().joinToString("") { "%02x".format(it) } != p.sha256) {
            part.delete()
            throw Damaged()
        }
        SafeWrite.replace(part, whole)
    }
}
