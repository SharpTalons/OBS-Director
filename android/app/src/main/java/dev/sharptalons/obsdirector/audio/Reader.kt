package dev.sharptalons.obsdirector.audio

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The way to the start of a play: two threads of its own that nothing else is ever put on, so finding the files never
 * waits behind a waveform or anything else.
 */
object PlayPath {
    val dispatcher = java.util.concurrent.Executors.newFixedThreadPool(2) { run -> Thread(run, "play").apply { isDaemon = true } }
        .asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    /** for tests, which have no main thread */
    @Volatile internal var mainForTests: CoroutineDispatcher? = null

    /** [find] the files here, then [hand] them over on the main thread. */
    fun <T> start(find: suspend () -> T, hand: (T) -> Unit) = scope.launch {
        val found = find()
        withContext(mainForTests ?: Dispatchers.Main) { hand(found) }
    }
}

/** Thrown out of a decode nobody waits for any more. */
class ReadStopped : RuntimeException()

/**
 * The one place sound is read for waveforms: one low-priority thread of its own, one read at a time. What a screen waits
 * for goes before the rest; asked twice for the same [key], it is read once; a read nobody waits for is dropped, or stopped
 * where it is. A read asks `go` all the way through: it waits there while a play is starting, and throws [ReadStopped].
 */
class Reader(name: String) {
    private class Job(val key: String, val work: (() -> Boolean) -> Any?) {
        var screen = 0
        var other = 0
        val result = CompletableDeferred<Any?>()
        val wanted get() = screen + other > 0
    }

    private val lock = Object()
    private val jobs = LinkedHashMap<String, Job>()
    @Volatile private var heldUntil = 0L
    /** whether sound is coming out now: the read then goes on gently */
    @Volatile var sounding: () -> Boolean = { false }
    /** how many reads were begun */
    @Volatile var started = 0
        private set

    private val thread = Thread({ loop() }, name).apply { isDaemon = true }.also { it.start() }

    @Suppress("UNCHECKED_CAST")
    suspend fun <T> read(key: String, screen: Boolean = true, work: (go: () -> Boolean) -> T): T {
        val job = synchronized(lock) {
            jobs.getOrPut(key) { Job(key, work) }.also { if (screen) it.screen++ else it.other++; lock.notifyAll() }
        }
        try {
            return job.result.await() as T
        } finally {
            synchronized(lock) {
                if (screen) job.screen-- else job.other--
                // not begun yet, it is simply dropped; under way, it sees at its next step
                if (!job.wanted && job !== running) jobs.remove(key, job)
            }
        }
    }

    /** A play is starting: reads wait until [release], or [forMs] at the most. */
    fun hold(forMs: Long = 4_000) { heldUntil = System.nanoTime() + forMs * 1_000_000 }

    fun release() { heldUntil = 0 }

    private fun held() = heldUntil != 0L && System.nanoTime() < heldUntil

    private var running: Job? = null

    private fun next(): Job? = jobs.values.firstOrNull { it.screen > 0 } ?: jobs.values.firstOrNull { it.wanted }

    private fun loop() {
        // (not there in tests on the computer)
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
        while (true) {
            val job = synchronized(lock) {
                var n = next()
                while (n == null) { lock.wait(); n = next() }
                running = n
                n
            }
            var steps = 0
            val go = {
                while (held() && job.wanted) Thread.sleep(5)
                if (!job.wanted) throw ReadStopped()
                // something on screen is waiting behind a read no screen waits for: this one is put back
                if (job.screen == 0 && synchronized(lock) { jobs.values.any { it !== job && it.screen > 0 } }) throw ReadStopped()
                if (++steps % 16 == 0 && sounding()) Thread.sleep(2)
                true
            }
            val done = runCatching { started++; job.work(go) }
            synchronized(lock) {
                running = null
                jobs.remove(job.key, job)
                when (val e = done.exceptionOrNull()) {
                    null -> job.result.complete(done.getOrNull())
                    // put back, at the end of the line
                    is ReadStopped -> if (job.wanted) jobs[job.key] = job else job.result.cancel()
                    else -> job.result.completeExceptionally(e)
                }
            }
        }
    }

    companion object {
        /** the app's one */
        val waves by lazy { Reader("waveform-reader") }
    }
}

/** Where the time of a play went, from the tap to the first sound, when it was long enough to be noticed. */
class PlayTiming {
    private var tapped = 0L
    private var finding = 0L
    private var found = 0L

    fun tap(at: Long) { tapped = at; finding = 0; found = 0 }
    fun finding(at: Long) { finding = at }
    fun found(at: Long) { found = at }

    /** Sound is coming out: the line for the log, or null (quick, or already said). */
    fun sound(at: Long): String? {
        val from = tapped.takeIf { it > 0 } ?: return null
        tapped = 0
        if (at - from <= 500) return null
        val began = finding.takeIf { it >= from } ?: from
        val had = found.takeIf { it >= began } ?: began
        return "A play took ${at - from} ms from tap to sound: waiting ${began - from} ms, finding the files ${had - began} ms, the player ${at - had} ms."
    }
}
