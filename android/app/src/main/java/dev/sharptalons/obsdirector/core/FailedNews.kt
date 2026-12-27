package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.service.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** [FailedVideos] on this phone: what it remembers on disk, and its messages as a notification and in the app. */
internal class FailedNews(private val scope: CoroutineScope) {
    private fun store() = File(Director.appContext().filesDir, "videos-failed.json")
    private val failed by lazy { FailedVideos(runCatching { Json.decodeFromString<Map<String, String>>(store().readText()) }.getOrNull()) }
    /** tag -> its words in the app, to take back one not yet seen */
    private val said = HashMap<String, String>()

    @Synchronized
    fun look(jobs: List<VideoJob>) {
        val before = failed.known
        val look = failed.look(jobs, Prefs.settings.value.deviceName, Director.canSendClipList.value)
        if (failed.known != before) save()
        takeAway(look.takeAway)
        look.say?.let { tell(it, jobs) }
    }

    @Synchronized
    fun seen(job: VideoJob) {
        val before = failed.known
        takeAway(failed.seen(job))
        if (failed.known != before) save()
    }

    private fun save() {
        runCatching { SafeWrite.text(store(), Json.encodeToString(failed.known.orEmpty())) }
    }

    private fun takeAway(tags: Set<String>) = tags.forEach { tag ->
        Notifier.cancelVideoFailed(Director.appContext(), tag)
        if (said.remove(tag).let { it != null && it == Director.toast.value }) Director.clearToast()
    }

    private fun tell(n: FailedNotice, jobs: List<VideoJob>) {
        val job = n.jobs.singleOrNull()
        // Download when ready, waiting for this very job
        val wish = job?.let { PhoneVideos.wanted.value["${it.file}|${it.clipId}"] }
        val mine = job?.let { j -> ClipLists.of(ClipStore.recordings.value, j.file).firstOrNull { it.id == j.clipId } }
        val downloads = wish != null && Director.canSendClipList.value &&
            Wishes.next(wish, mine?.let(VideoQueue::cut), jobs).let { (next, j) -> next == Wishes.Next.FAILED && j?.id == job.id }
        fun listed() = job?.let { j -> Booth.lists.value[j.file]?.firstOrNull { it.id == j.clipId }?.fromMs }
        fun show() {
            val m = failedMessage(n, mine?.startMs ?: listed() ?: 0, downloads) { ownNumber(ClipStore.recordings.value, it.clipId) }
            val words = "${m.title} · ${m.text}"
            said[n.tag] = words
            Director.toast(words, open = m.open)
            Notifier.videoFailed(Director.appContext(), n.tag, m.title, m.text, m.open)
        }
        if (job == null || mine != null || listed() != null) show()
        // the sentence may say where the clip begins: its booth list is asked for first
        else scope.launch {
            Booth.fetch(job.file)
            synchronized(this@FailedNews) { if (failed.known?.get(job.id) == n.tag) show() }
        }
    }
}
