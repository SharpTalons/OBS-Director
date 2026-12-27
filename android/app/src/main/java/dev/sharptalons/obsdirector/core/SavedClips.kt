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

    private var prefs: SharedPreferences? = null
    private val state = MutableStateFlow<Map<String, Saved>>(emptyMap())
    val saved: StateFlow<Map<String, Saved>> get() = state

    /** Reads what is kept; does nothing the second time. */
    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences("savedclips", Context.MODE_PRIVATE)
        prefs = sp
        state.value = sp.all.mapNotNull { (key, v) ->
            (v as? String)?.let { key to Saved(it.substringBefore('\n'), it.substringAfter('\n', "")) }
        }.toMap()
    }

    /** The clip's times and cut-outs in a few characters: when they differ from [Saved.cut], the clip changed since. */
    fun cutOf(c: Clip): String = "${c.startMs}-${c.endMs}" + c.cleanSkips().joinToString("") { ",${it.fromMs}-${it.toMs}" }

    @Synchronized
    fun remember(context: Context, clip: String, address: String, cut: String) {
        init(context)
        state.value = state.value + (clip to Saved(address, cut))
        prefs?.edit()?.putString(clip, "$address\n$cut")?.apply()
    }

    /** The saved files at [from] are at [to] now; false when that couldn't be written down. */
    @Synchronized
    internal fun moved(context: Context, from: List<String>, to: String): Boolean {
        init(context)
        val changed = state.value.filterValues { it.address in from }.mapValues { it.value.copy(address = to) }
        if (changed.isEmpty()) return true
        state.value = state.value + changed
        val edit = prefs?.edit() ?: return false
        changed.forEach { (key, s) -> edit.putString(key, "${s.address}\n${s.cut}") }
        return edit.commit()
    }
}
