package dev.sharptalons.obsdirector.core

import android.content.Context
import android.os.Environment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Brings what older versions saved in Movies, Music and Download › OBS Director into the one main folder ([FolderMover]),
 * once the app may write there and the person hasn't chosen a folder of their own: at app start, and just after the access
 * is given. Off the main thread, one run at a time.
 */
object FolderMove {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)
    /** whether the app had the access the last time it was looked at */
    @Volatile private var had = false

    /** The app came to the front: a run if the access has just been given. */
    fun look(context: Context) {
        val has = SavedFiles.hasAccess(context)
        val new = has && !had
        had = has
        if (new) start(context)
    }

    fun start(context: Context) {
        val app = context.applicationContext
        had = SavedFiles.hasAccess(app)
        if (!wanted(app) || !running.compareAndSet(false, true)) return
        scope.launch {
            try { run(app) }
            catch (e: Exception) { AppLog.w("files", "Couldn't move the saved files: ${e.message}") }
            finally { running.set(false) }
        }
    }

    private fun wanted(app: Context) = SavedFiles.hasAccess(app) && Prefs.settings.value.filesTree.isEmpty()

    private fun run(app: Context) {
        val old = listOf(Environment.DIRECTORY_MOVIES, Environment.DIRECTORY_MUSIC, Environment.DIRECTORY_DOWNLOADS)
            .map { File(Environment.getExternalStoragePublicDirectory(it), SavedFiles.MAIN) }
        SavedClips.init(app)
        // which file each video's and clip's saved copy stands for, while they are all still where they were
        val savedAt = synchronized(SavedFiles.lock) {
            (PhoneVideos.videos.value.values.map { it.savedUri } + SavedClips.saved.value.values.map { it.address }).filter { it.isNotEmpty() }.distinct()
                .mapNotNull { address -> SavedFiles.pathOf(app, address)?.let { File(it).canonicalPath to address } }
                .groupBy({ it.first }, { it.second })
        }
        val result = FolderMover(
            main = SavedFiles.mainFolder(), old = old, journal = File(app.filesDir, "folder-move"), savedAt = savedAt,
            store = { from, to -> PlainFiles.addressOf(to).let { at -> PhoneVideos.moved(from, at) && SavedClips.moved(app, from, at) } },
            lock = SavedFiles.lock, log = { AppLog.w("files", it) },
            goOn = { wanted(app) },
            onMoved = { from, to -> SavedFiles.movedTo(from.path, to) },
        ).run()
        SavedFiles.scan(app, result.touched)
        if (result.moved > 0) {
            AppLog.i("files", "Moved ${result.moved} saved files into ${SavedFiles.MAIN}; ${result.failed} stayed where they were.")
            Director.toast("Your files are now in one folder: ${SavedFiles.MAIN}")
        }
    }
}
