package dev.sharptalons.obsdirector.core

import android.os.Build
import dev.sharptalons.obsdirector.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * The JNI part (app/src/main/cpp): whisper.cpp, built twice. Only arm64 phones have it. The native functions are private
 * and every way to them loads the library first, so none can be reached without it. Loading reads from storage: never on
 * the main thread. One thread uses a handle; only [stopping] and [percent] may be called from another.
 */
internal object CaptionNative {
    const val CANT_RUN = "Captions can't run on this phone"

    private var loaded: Boolean? = null
    private val broken = MutableStateFlow(false)
    /** the library was tried and couldn't be loaded: it isn't tried again */
    val cantRun: StateFlow<Boolean> get() = broken

    /** for the tests on a computer: a build of the library for it (src/test/cpp); never in a release */
    private val hostLibrary: String?
        get() = if (!BuildConfig.DEBUG) null else System.getProperty("obsd.captions.lib")?.takeIf { it.isNotEmpty() }

    /** whether this phone can generate captions at all */
    val supported: Boolean
        get() = hostLibrary != null || runCatching { Build.SUPPORTED_64_BIT_ABIS.orEmpty().contains("arm64-v8a") }.getOrDefault(false)

    /** The faster build where every core has dotprod and fp16, as /proc/cpuinfo names them. */
    fun libraryFor(cpuinfo: String): String {
        val cores = cpuinfo.lineSequence().filter { it.startsWith("Features") }.map { it.substringAfter(':').trim().split(' ').toSet() }.toList()
        return if (cores.isNotEmpty() && cores.all { "asimddp" in it && "asimdhp" in it }) "captions_dot" else "captions_v8"
    }

    @Synchronized
    fun load(): Boolean = loaded ?: (supported && runCatching {
        val host = hostLibrary
        if (host != null) System.load(host)
        else System.loadLibrary(libraryFor(runCatching { File("/proc/cpuinfo").readText() }.getOrDefault("")))
    }.onFailure {
        broken.value = true
        AppLog.w("captions", "Couldn't load the captions library: ${it.message}")
    }.isSuccess).also { loaded = it }

    /** for tests */
    @Synchronized
    fun forget() { loaded = null; broken.value = false }

    /** 0 when a model can't be read, there isn't the memory, or the library can't be loaded */
    fun open(model: String, vad: String, threads: Int): Long = if (load()) nativeOpen(model, vad, threads) else 0L
    fun close(handle: Long) { if (load()) nativeClose(handle) }
    fun stopping(handle: Long, stop: Boolean) { if (load()) nativeStopping(handle, stop) }
    /** how many threads the next piece is listened to on; only the thread that uses the handle */
    fun threads(handle: Long, threads: Int) { if (load()) nativeThreads(handle, threads) }
    fun percent(handle: Long): Int = if (load()) nativePercent(handle) else 0
    /** pairs of start and end in ms; null when stopped or failed */
    fun speech(handle: Long, samples: FloatArray, count: Int): FloatArray? = if (load()) nativeSpeech(handle, samples, count) else null
    /** see [Heard.read]; null when stopped or failed */
    fun transcribe(handle: Long, samples: FloatArray, count: Int, language: String): ByteArray? =
        if (load()) nativeTranscribe(handle, samples, count, language) else null

    private external fun nativeOpen(model: String, vad: String, threads: Int): Long
    private external fun nativeClose(handle: Long)
    private external fun nativeStopping(handle: Long, stop: Boolean)
    private external fun nativeThreads(handle: Long, threads: Int)
    private external fun nativePercent(handle: Long): Int
    private external fun nativeSpeech(handle: Long, samples: FloatArray, count: Int): FloatArray?
    private external fun nativeTranscribe(handle: Long, samples: FloatArray, count: Int, language: String): ByteArray?
}
