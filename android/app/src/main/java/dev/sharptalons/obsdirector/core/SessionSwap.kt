package dev.sharptalons.obsdirector.core

import android.content.Context
import android.os.Process
import android.os.SystemClock
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.audio.PcmCodec
import dev.sharptalons.obsdirector.audio.Reader
import dev.sharptalons.obsdirector.audio.PhoneCodec
import dev.sharptalons.obsdirector.service.SwapService
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Puts OBS's sound into a session where OBS was recording: the session stays one continuous sound, from the moment the phone
 * connected to the moment it left. The work itself is [Swapper]'s; this is when it happens, and what the screens see.
 */
object SessionSwap {
    /** Where a session's swap is. A session that isn't in [states] has nothing going on. */
    sealed interface State {
        /** its OBS sound is here, and the swap starts once the session has ended */
        data object AfterSession : State
        /** the new sound is being made, 0..100 */
        data class Working(val percent: Int) : State
        /** not enough room on the phone: [needMb] more is needed */
        data class NoRoom(val needMb: Long) : State
        /** [files] couldn't be put in: those parts keep the phone's sound, and the copies stay for another try */
        data class Failed(val files: List<String>, val why: String) : State
    }

    internal val state = MutableStateFlow<Map<String, State>>(emptyMap())
    /** by session ([Recording.file]) */
    val states: StateFlow<Map<String, State>> get() = state

    private val wake = Channel<Unit>(Channel.CONFLATED)
    /** asked to be tried again, not yet taken up */
    internal val retries: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Tries session [file] again after [State.Failed] or [State.NoRoom]. */
    fun retry(file: String) {
        state.value = state.value - file
        retries += file
        ClipStore.update(file) { r -> r.copy(obs = r.obs.map { if (it.alignFailed) it.copy(alignFailed = false) else it }) }
        wake.trySend(Unit)
    }

    private val holds = HashMap<String, Int>()

    /**
     * While a screen works on session [file]'s times (the sound editor, Clip Studio), its new sound isn't switched in
     * under it: hold on opening, [release] on leaving.
     */
    @Synchronized
    fun hold(file: String) { holds[file] = (holds[file] ?: 0) + 1 }

    @Synchronized
    fun release(file: String) {
        val left = (holds[file] ?: 1) - 1
        if (left > 0) holds[file] = left else holds.remove(file)
        wake.trySend(Unit)
    }

    @Synchronized
    internal fun held(file: String) = file in holds

    // ------------------------------------------------------------- on the phone

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    fun init(context: Context) {
        val app = context.applicationContext
        val first = !Moved.init(app.filesDir)
        val host = phoneHost(app)
        if (first && ClipStore.loadedOk) takeOver(host)
        val thread = java.util.concurrent.Executors.newSingleThreadExecutor { run ->
            Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); run.run() }, "session-swap")
        }
        val scope = CoroutineScope(SupervisorJob() + thread.asCoroutineDispatcher())
        val swapper = Swapper(host)
        val tidy = SessionTidy(tidyHost(app))
        scope.launch {
            // only what can make a difference: not the clips and lengths a running session changes all the time
            combine(
                ClipStore.recordings.map { l -> l.filter { it.session }.map { listOf(it.file, it.live, it.obs.size, it.segments.size) } }.distinctUntilChanged(),
                SyncManager.syncs.map { m -> m.values.map { Triple(it.file, it.state, it.takenIn) } }.distinctUntilChanged(),
            ) { _, _ -> }.debounce(2000).collect { wake.trySend(Unit) }
        }
        scope.launch {
            while (true) {
                // and now and then: room may have been made, or listening may have ended
                withTimeoutOrNull(60_000) { wake.receive() }
                runCatching { swapper.pass() }.onFailure { AppLog.e("swap", "Putting OBS's sound into a session failed.", it) }
                // what captions and projects there are must be read before sessions are moved
                if (CaptionStore.loaded) runCatching { tidy.pass() }.onFailure { AppLog.e("session", "Looking after the sessions failed.", it) }
                host.working(null)
            }
        }
    }

    /**
     * Once, after the update: times lined up by the version before now count in the recording's own time too (not a change
     * to anything sent or made), and a stretch it couldn't line up is tried again.
     */
    private fun takeOver(host: SwapHost) {
        for (r in ClipStore.recordings.value) {
            if (!r.session) continue
            if (r.obs.any { it.alignMs != null }) Swapper.moved(r.copy(obs = r.obs.map { it.copy(alignMs = null) }), r, host)
            if (r.obs.any { it.alignFailed }) ClipStore.update(r.file) { x -> x.copy(obs = x.obs.map { it.copy(alignFailed = false) }) }
        }
        Moved.save()
    }

    private fun tidyHost(app: Context) = object : TidyHost {
        override val dir: File get() = app.filesDir
        override fun busy(file: String): Boolean {
            val played = ClipPlayer.playback.value
            return held(file) || Director.sessionId == file || Director.noteFor.value?.first == file || played.playing && file in played.key ||
                Busy.now.value.any { file in it }
        }

        override fun silentFile(piece: File): Boolean {
            val ms = Rescue.lengthOf(piece) ?: return false
            val values = kotlinx.coroutines.runBlocking {
                Reader.waves.read("loud:${piece.path}|${piece.length()}", screen = false) { on -> PcmCodec.loudness(piece, ms) { on() } }
            } ?: return false
            return Quiet.silent(values.asList(), 0, values.size * 100L)
        }

        override fun moved(from: String, into: String, clip: Clip, by: Long) {
            SavedClips.init(app)
            SavedClips.rename("$from:${clip.id}", "$into:${clip.id}", SavedClips.cutOf(Sessions.later(clip, -by)), SavedClips.cutOf(clip))
            CaptionStore.shift(clip, by)
            SwapProjects.joined(from, into, clip.id, by)
        }

        override fun settle() {
            kotlinx.coroutines.runBlocking { StudioProjects.flush() }
            SafeWrite.flush()
        }

        override fun removedEmpty() = Director.saidEmptyRemoved()
    }

    private fun phoneHost(app: Context) = object : SwapHost {
        override val codec = PhoneCodec
        override val version = dev.sharptalons.obsdirector.BuildConfig.VERSION_NAME
        override val dir: File get() = app.filesDir
        override fun syncs() = SyncManager.syncs.value
        override fun copyOf(file: String): File? = ClipKeeper.obsCopy(file)?.let(::File)
        override fun takeIn(file: String) = SyncManager.takeIn(file)
        override fun freeBytes(): Long = ClipStore.sessionsDir.usableSpace

        // as syncing waits: never in the way of listening
        override fun mayWork() = !(Director.listening.value && Director.link.value == LinkState.CONNECTED && Director.status.value.recActive ||
            SystemClock.elapsedRealtime() - Director.lastDropoutAt < 10_000)

        override fun busyWith(rec: Recording): Boolean = held(rec.file) || Director.noteFor.value?.first == rec.file ||
            // (whatever plays may be reading the old sound)
            ClipPlayer.playback.value.sounding

        override fun working(percent: Int?) = SwapService.working(app, percent)

        override fun sent(file: String, was: List<Clip>, now: List<Clip>) {
            Director.movedSent(file, was, now)
            Booth.moved(file, was, now)
        }

        override fun switched(before: Recording, after: Recording) {
            SavedClips.init(app)
            for (c in after.clips) {
                val old = before.clips.firstOrNull { it.id == c.id } ?: continue
                // unchanged but for where it now stands: the file saved from it is still of this clip
                if (c.endMs - c.startMs == old.endMs - old.startMs) SavedClips.recut("${after.file}:${c.id}", SavedClips.cutOf(old), SavedClips.cutOf(c))
            }
            // what is paused holds a place in the old sound, and its files
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (!ClipPlayer.playback.value.sounding) ClipPlayer.stop()
            }
        }

        override fun cutClips(rec: Recording) = rec.clips.forEach { ClipKeeper.schedule(rec.file, it.id) }
        override suspend fun soundFor(rec: Recording, c: Clip): Boolean = ClipKeeper.fileOf(c) != null || ClipKeeper.addFromObs(rec.file, c.id)
    }
}
