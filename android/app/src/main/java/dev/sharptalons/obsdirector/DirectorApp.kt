package dev.sharptalons.obsdirector

import android.app.Application
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.service.Notifier
import dev.sharptalons.obsdirector.update.UpdateController

class DirectorApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // first, so anything that goes wrong while starting is in the log
        dev.sharptalons.obsdirector.core.AppLog.init(this)
        Prefs.init(this)
        ClipStore.init(this)
        dev.sharptalons.obsdirector.core.SoundLengths.init(this)
        dev.sharptalons.obsdirector.core.ClipKeeper.init(this)
        Notifier.createChannels(this)
        Director.init(this)
        dev.sharptalons.obsdirector.core.PhoneVideos.init(this)
        dev.sharptalons.obsdirector.core.StudioProjects.init(this)
        pruneStudioProjects()
        dev.sharptalons.obsdirector.audio.ClipPlayer.init(this)
        dev.sharptalons.obsdirector.audio.PlayFocus.init(this)
        // a playing clip's name and controls on the lock screen
        dev.sharptalons.obsdirector.service.ClipMedia.init(this)
        // files the old automatic copy left in Music › OBS Director go; then what older versions saved in Movies, Music
        // and Download moves into the one OBS Director folder
        dev.sharptalons.obsdirector.core.Exports.removeOldCopies(this) { dev.sharptalons.obsdirector.core.FolderMove.start(this) }
        // AAC copies of OBS recordings on their way to this phone, carried on from where they stopped
        dev.sharptalons.obsdirector.core.SyncManager.init(this)
        // choppy clips take the clean sound of a synced OBS copy
        dev.sharptalons.obsdirector.core.RepairManager.init(this)
        dev.sharptalons.obsdirector.core.PhoneBattery.init(this)
        dev.sharptalons.obsdirector.core.Feedback.init(this)
        UpdateController.init(this)
        // clips made before this version, or whose copy was never finished, get their own sound now
        dev.sharptalons.obsdirector.core.ClipKeeper.catchUp()
        // session audio past the days chosen goes, once every clip in it has its own copy
        ClipStore.pruneOldAudio(Prefs.settings.value.keepDays)
        dev.sharptalons.obsdirector.core.AppLog.unexpectedExit?.let {
            Director.toast("Android closed the app last time ($it). Settings › Troubleshooting has the log.")
        }
    }

    /** Clip Studio projects of clips that no longer exist go; only once the clips were really read (never from an empty list that failed to load). */
    private fun pruneStudioProjects() {
        if (!ClipStore.loadedOk) return
        val recordings = ClipStore.recordings.value
        // a clip's project is kept under its recording or any OBS file of it (a video's key), and shared booth clips under their recording
        val keys = HashSet<String>()
        for (r in recordings) for (c in r.clips) { keys += "${r.file}|${c.id}"; r.obsFiles().forEach { keys += "$it|${c.id}" } }
        val files = recordings.map { it.file }.toSet()
        dev.sharptalons.obsdirector.core.StudioProjects.prune(keys, keep = { k -> k.substringBefore('|') in files && k.substringAfter('|').startsWith("booth-") })
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        dev.sharptalons.obsdirector.core.AppLog.w("memory", "Android asked the app to free memory (level $level).")
    }

    override fun onLowMemory() {
        super.onLowMemory()
        dev.sharptalons.obsdirector.core.AppLog.w("memory", "The phone is low on memory.")
    }
}
