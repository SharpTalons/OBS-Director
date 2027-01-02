package dev.sharptalons.obsdirector.core

import android.os.Build
import dev.sharptalons.obsdirector.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** What the translator gave: [text], and for its words where each starts and where the source word it goes with starts (UTF-8 bytes). */
class Translated(val text: String, val align: List<Pair<Int, Int>>) {
    companion object {
        /** as the JNI part packs it */
        fun read(bytes: ByteArray): Translated {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val pairs = List(b.int) { b.int to b.int }
            return Translated(String(bytes, b.position(), b.remaining(), Charsets.UTF_8), pairs)
        }
    }
}

/**
 * The translator's JNI part (app/src/main/cpp/translate): Mozilla's translator. Only arm64 phones have it. The native
 * functions are private and every way to them loads the library first. Loading reads from storage: never on the main
 * thread. One thread uses a handle.
 */
internal object TranslateNative {
    const val CANT_RUN = "Translating can't run on this phone"

    private var loaded: Boolean? = null
    private val broken = MutableStateFlow(false)
    val cantRun: StateFlow<Boolean> get() = broken

    /** for the tests on a computer: a build of the library for it (see the CMakeLists); never in a release */
    private val hostLibrary: String?
        get() = if (!BuildConfig.DEBUG) null else System.getProperty("obsd.translate.lib")?.takeIf { it.isNotEmpty() }

    val supported: Boolean
        get() = hostLibrary != null || runCatching { Build.SUPPORTED_64_BIT_ABIS.orEmpty().contains("arm64-v8a") }.getOrDefault(false)

    @Synchronized
    fun load(): Boolean = loaded ?: (supported && runCatching {
        val host = hostLibrary
        if (host != null) System.load(host) else System.loadLibrary("translate")
    }.onFailure {
        broken.value = true
        AppLog.w("captions", "Couldn't load the translator: ${it.message}")
    }.isSuccess).also { loaded = it }

    /** for tests */
    @Synchronized
    fun forget() { loaded = null; broken.value = false }

    /** 0 when a model can't be read, there isn't the memory, or the library can't be loaded. [second] may be empty. */
    fun open(first: String, second: String): Long = if (load()) nativeOpen(first.toByteArray(), second.toByteArray()) else 0L
    fun translate(handle: Long, text: String): Translated? = if (load()) nativeTranslate(handle, text.toByteArray())?.let(Translated::read) else null
    fun close(handle: Long) { if (load()) nativeClose(handle) }

    /** why [open] or [translate] just gave nothing: "memory", or the engine's own words */
    fun why(): String = if (load()) String(nativeWhy(), Charsets.UTF_8) else ""

    private external fun nativeWhy(): ByteArray
    private external fun nativeOpen(first: ByteArray, second: ByteArray): Long
    private external fun nativeTranslate(handle: Long, text: ByteArray): ByteArray?
    private external fun nativeClose(handle: Long)
}
