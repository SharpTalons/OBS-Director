package dev.sharptalons.obsdirector.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Where each clip's sound was last saved on the phone (OBS Director › Clips), so Clip info can say it. The address is the
 * one [SavedFiles.save] gave, kept up to date by [FolderMove] as a video's is. [Saved.cut] is the clip as it was saved.
 */
object SavedClips {
    data class Saved(val address: String, val cut: String)

    @Volatile private var prefs: SharedPreferences? = null
    private val state = MutableStateFlow<Map<String, Saved>>(emptyMap())
    val saved: StateFlow<Map<String, Saved>> get() = state

    /**
     * Reads what is kept; does nothing the second time. It reads the phone: not on the main thread. Once read it takes no
     * lock, so nothing waits here behind a move's writing.
     */
    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs == null) load(context.applicationContext.getSharedPreferences("savedclips", Context.MODE_PRIVATE))
        }
    }

    @Synchronized
    internal fun load(sp: SharedPreferences) {
        state.value = sp.all.mapNotNull { (key, v) ->
            (v as? String)?.let { key to Saved(it.substringBefore('\n'), it.substringAfter('\n', "")) }
        }.toMap()
        // last: [init] takes this as "read"
        prefs = sp
    }

    /** The clip's times and cut-outs in a few characters: when they differ from [Saved.cut], the clip changed since. */
    fun cutOf(c: Clip): String = "${c.startMs}-${c.endMs}" + c.cleanSkips().joinToString("") { ",${it.fromMs}-${it.toMs}" }

    @Synchronized
    fun remember(context: Context, clip: String, address: String, cut: String) {
        init(context)
        state.value = state.value + (clip to Saved(address, cut))
        prefs?.edit()?.putString(clip, "$address\n$cut")?.apply()
    }

    /** The clip [clip] is at other times of its session now, its sound the same: its saved file stays up to date. */
    @Synchronized
    fun recut(clip: String, was: String, now: String) {
        val s = state.value[clip]?.takeIf { it.cut == was && was != now } ?: return
        state.value = state.value + (clip to s.copy(cut = now))
        prefs?.edit()?.putString(clip, "${s.address}\n$now")?.apply()
    }

    /** The clip is kept under another name [to] now, and its times moved: its saved file stays with it. Safe to do twice. */
    @Synchronized
    fun rename(from: String, to: String, was: String, now: String) {
        val s = state.value[from] ?: return
        val next = if (s.cut == was) s.copy(cut = now) else s
        state.value = state.value - from + (to to next)
        prefs?.edit()?.remove(from)?.putString(to, "${next.address}\n${next.cut}")?.apply()
    }

    /** The saved files at [from] are at [to] now; false when that couldn't be written down. */
    internal fun moved(context: Context, from: List<String>, to: String): Boolean {
        init(context)
        return move(from, to)
    }

    /** Written down first, then taken up: after a failed write the old address still stands, for the retry to find. */
    @Synchronized
    internal fun move(from: List<String>, to: String): Boolean {
        val changed = state.value.filterValues { it.address in from }.mapValues { it.value.copy(address = to) }
        if (changed.isEmpty()) return true
        val edit = prefs?.edit() ?: return false
        changed.forEach { (key, s) -> edit.putString(key, "${s.address}\n${s.cut}") }
        if (!edit.commit()) return false
        state.value = state.value + changed
        return true
    }
}
