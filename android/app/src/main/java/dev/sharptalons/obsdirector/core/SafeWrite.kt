package dev.sharptalons.obsdirector.core

import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.concurrent.Executors

/**
 * Writing the app's own files so that a phone switching off never leaves one empty: the new text is written beside the
 * file, forced to storage, put in its place in one step, and the folder forced too. Without the force, the new name can
 * reach storage before the bytes do, and after a restart the file is there with nothing in it.
 *
 * Writing is done on two threads of its own, so no screen waits for storage: [now] and [urgent] are the list's, which
 * nothing slow is ever put on; [later] and [after] are for everything else. Each runs its jobs in the order asked.
 */
object SafeWrite {
    private fun thread(name: String) = Executors.newSingleThreadExecutor { r -> Thread(r, name).apply { isDaemon = true } }
    private val list = thread("obs-director-list")
    private val io = thread("obs-director-writer")
    private val waiting = HashMap<String, () -> Unit>()

    /** Puts what [fill] writes in [target]'s place; false (and [target] as it was) when it couldn't be done. */
    fun write(target: File, fill: (OutputStream) -> Unit): Boolean = runCatching {
        val beside = File(target.path + ".tmp")
        target.parentFile?.mkdirs()
        FileOutputStream(beside).use { raw ->
            val out = raw.buffered()
            fill(out)
            out.flush()
            raw.fd.sync()
        }
        replace(beside, target)
        onWrite?.invoke(target)
        true
    }.onFailure { AppLog.w("store", "Couldn't save ${target.name}: ${it.message}") }.getOrDefault(false)

    fun text(target: File, text: String): Boolean = write(target) { it.write(text.toByteArray(Charsets.UTF_8)) }

    /** [from] takes [to]'s place in one step, and the folder is forced to storage. */
    fun replace(from: File, to: File) {
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        to.parentFile?.let(::syncFolder)
    }

    /** Forces a finished file to storage (one made by an encoder, say); where it can't be done, nothing happens. */
    fun sync(file: File) {
        if (!file.isFile) return
        runCatching { FileOutputStream(file, true).use { it.fd.sync() } }
        file.parentFile?.let(::syncFolder)
    }

    private fun syncFolder(dir: File) {
        runCatching { FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) } }
    }

    /** for tests: told each file as it is put in place */
    @Volatile internal var onWrite: ((File) -> Unit)? = null

    /** As [later], on the list's thread. */
    internal fun now(key: String, job: () -> Unit) = once(list, key, job)

    /** As [after], on the list's thread. */
    internal fun urgent(job: () -> Unit) = list.execute { run(job) }

    /** [job] on the writer thread; of several asked for [key] before its turn comes, only the last runs. */
    fun later(key: String, job: () -> Unit) = once(io, key, job)

    private fun once(on: java.util.concurrent.ExecutorService, key: String, job: () -> Unit) {
        synchronized(waiting) {
            if (waiting.put(key, job) != null) return
        }
        on.execute { synchronized(waiting) { waiting.remove(key) }?.let(::run) }
    }

    /** [job] on the writer thread, after everything asked of it before. */
    fun after(job: () -> Unit) = io.execute { run(job) }

    private fun run(job: () -> Unit) {
        runCatching(job).onFailure { AppLog.w("store", "Saving failed: ${it.message}") }
    }

    /** Waits until everything asked for so far is written, the list first; false when that took longer than [timeoutMs]. */
    fun flush(timeoutMs: Long = 5_000): Boolean {
        val end = System.nanoTime() + timeoutMs * 1_000_000
        // the list's jobs may hand work to the other thread, so that one is waited for second
        return listOf(list, io).all { on ->
            runCatching { on.submit {}.get((end - System.nanoTime()).coerceAtLeast(0), java.util.concurrent.TimeUnit.NANOSECONDS) }.isSuccess
        }
    }

    /**
     * Keeps a file that couldn't be read, under filesDir/rescue, before anything writes over it. A copy already kept is
     * never replaced.
     */
    fun setAside(file: File) {
        runCatching {
            if (!file.isFile) return
            val to = File(File(file.parentFile, "rescue").apply { mkdirs() }, "${file.name}-${file.lastModified()}-${file.length()}")
            if (to.exists()) return
            file.copyTo(to)
            to.setLastModified(file.lastModified())
            sync(to)
        }.onFailure { AppLog.w("store", "Couldn't keep a copy of ${file.name}: ${it.message}") }
    }
}
