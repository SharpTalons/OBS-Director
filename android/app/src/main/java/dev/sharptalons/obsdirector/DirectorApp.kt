package dev.sharptalons.obsdirector

import kotlinx.coroutines.launch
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
        // old log files may now be rolled away, unless a rescue still has to read them
        dev.sharptalons.obsdirector.core.AppLog.holdOldLogs = ClipStore.rescue.value.needed
        dev.sharptalons.obsdirector.core.SoundLengths.init(this)
        dev.sharptalons.obsdirector.core.ClipKeeper.init(this)
        Notifier.createChannels(this)
        Director.init(this)
        // every kept waveform is read into memory off this thread, and missing ones are made
        dev.sharptalons.obsdirector.core.Outlines.start(this)
        // the projects first: a video tied to its clip again takes them with it
        dev.sharptalons.obsdirector.core.StudioProjects.init(this)
        dev.sharptalons.obsdirector.core.PhoneVideos.init(this)
        pruneStudioProjects()
        // what was looked through of videos long unused
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching { dev.sharptalons.obsdirector.core.SubjectFinder.prune(this@DirectorApp) }
        }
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
        // and sessions take OBS's sound where it was recording
        dev.sharptalons.obsdirector.core.SessionSwap.init(this)
        dev.sharptalons.obsdirector.core.PhoneBattery.init(this)
        // captions: what is written is read behind, then the writing goes on where it was
        dev.sharptalons.obsdirector.core.CaptionStore.load(this)
        dev.sharptalons.obsdirector.core.CaptionSettings.load(this)
        dev.sharptalons.obsdirector.core.CaptionModel.init(this)
        dev.sharptalons.obsdirector.core.LanguageStore.init(this)
        dev.sharptalons.obsdirector.core.CaptionMaker.start(this)
        dev.sharptalons.obsdirector.core.Feedback.init(this)
        UpdateController.init(this)
        // the restore file, kept in OBS Director › Backup from here on (before a rescue, which reads it)
        dev.sharptalons.obsdirector.core.RestoreFile.init(this)
        // puts the list back together if it was lost, off this thread
        dev.sharptalons.obsdirector.core.RescueRun.start(this)
        // waveforms whose loudness was lost are drawn again, in the background
        dev.sharptalons.obsdirector.core.Waveforms.start(this)
        // what the Queue page shows: it only watches what the above already keep
        dev.sharptalons.obsdirector.core.Work.start(this)
        ClipStore.startNote?.let { Director.toast(it) }
        // clips made before this version, or whose copy was never finished, get their own sound now
        dev.sharptalons.obsdirector.core.ClipKeeper.catchUp()
        // session audio past the days chosen goes, once every clip in it has its own copy
        ClipStore.pruneOldAudio(Prefs.settings.value.keepDays)
        dev.sharptalons.obsdirector.core.AppLog.unexpectedExit?.let {
            Director.toast("Android closed the app last time ($it). Settings › Help and about has the log.")
        }
    }

    /** Clip Studio projects of clips that no longer exist go; only once the clips were really read (never from an empty list that failed to load). */
    private fun pruneStudioProjects() {
        if (!ClipStore.loadedOk) return
        // (nothing waits for an Undo at start: what was deleted and not yet gone is still a project, with its photos)
        val (photos, ofVideos) = dev.sharptalons.obsdirector.core.PhoneVideos.photoFiles()
        val kept = dev.sharptalons.obsdirector.core.studioKeeps(ClipStore.recordings.value)
        // a video on this phone whose clip isn't found yet keeps its projects
        val videoClips = dev.sharptalons.obsdirector.core.PhoneVideos.clipIds()
        dev.sharptalons.obsdirector.core.StudioProjects.prune(emptySet(), keep = { key -> kept(key) || key.split('|').getOrNull(1) in videoClips },
            loose = photos, alsoUsed = ofVideos,
            gone = { key -> key.split('|').getOrNull(1) in ClipStore.deleted.clips },
            protected = ClipStore.keep)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        dev.sharptalons.obsdirector.core.AppLog.w("memory", "Android asked the app to free memory (level $level).")
        // short of memory while in use, or close to being closed: the captions model goes
        // (every level but "your screens are hidden" asks for memory back)
        @Suppress("DEPRECATION")
        if (level == TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_BACKGROUND) dev.sharptalons.obsdirector.core.CaptionMaker.trim()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        dev.sharptalons.obsdirector.core.AppLog.w("memory", "The phone is low on memory.")
        dev.sharptalons.obsdirector.core.CaptionMaker.trim()
    }
}
