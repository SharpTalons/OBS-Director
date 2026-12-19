package dev.sharptalons.obsdirector.core

import android.content.Context
import dev.sharptalons.obsdirector.net.data
import dev.sharptalons.obsdirector.net.ok
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File

/** A clip's real video, brought from the PC to this phone (To phone). */
@Serializable
data class PhoneVideo(
    /** the OBS recording and the clip it's the video of */
    val obsFile: String,
    val clipId: String,
    /** the video job on the PC it came from, and the clip as it was then */
    val job: String,
    val sig: String = "",
    /** "720" or "full" */
    val quality: String,
    /** the working copy in the app's storage (played and edited from here) */
    val path: String,
    /** where it was saved for the person: OBS Director › Videos */
    val savedUri: String = "",
    val name: String = "",
    val bytes: Long = 0,
    val savedAt: Long = 0,
    val lengthMs: Long = 0,
    /** what Clip Studio added to it, in words ("lower third", "title"…); empty for the video as the PC made it */
    val additions: List<String> = emptyList(),
) {
    val key: String get() = "$obsFile|$clipId"
}

/**
 * The videos on this phone, one per clip: the controller asks the PC for a clip's finished
 * video at phone size (720p, made on the PC first) or full size, and it comes over Wi-Fi from the
 * PC's web port, then is saved to OBS Director › Videos. Listeners can't: only the controller gets
 * video from the PC.
 */
object PhoneVideos {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Context

    private val videosState = MutableStateFlow<Map<String, PhoneVideo>>(emptyMap())
    /** "obs file|clip id" -> its video on this phone */
    val videos: StateFlow<Map<String, PhoneVideo>> get() = videosState

    /** What a video on its way is doing: a few words and how far it is (0..1, or null when not known). */
    data class Coming(val words: String, val fraction: Float?)
    private val comingState = MutableStateFlow<Map<String, Coming>>(emptyMap())
    val coming: StateFlow<Map<String, Coming>> get() = comingState
    private val running = HashMap<String, Job>()

    private val json = Json { ignoreUnknownKeys = true }

    fun init(context: Context) {
        app = context.applicationContext
        videosState.value = runCatching {
            json.decodeFromString<List<PhoneVideo>>(store().readText()).filter { File(it.path).exists() }.associateBy { it.key }
        }.getOrDefault(emptyMap())
    }

    private fun store() = File(app.filesDir, "videos.json")
    private fun dir() = File(app.filesDir, "videos").apply { mkdirs() }

    private fun save() {
        runCatching { store().writeText(json.encodeToString(videosState.value.values.toList())) }
    }

    /** Rough sizes for the To phone sheet: the PC's videos are about 8 Mb/s, the phone copies 1.5. */
    fun estimate(lengthMs: Long, small: Boolean): Long = (lengthMs / 1000.0 * if (small) 190_000 else 1_000_000).toLong()

    /** Brings the video of [job] (a clip of [obsFile]) to this phone. */
    fun get(obsFile: String, clipId: String, job: VideoJob, small: Boolean, title: String, lengthMs: Long) {
        val key = "$obsFile|$clipId"
        if (running[key]?.isActive == true) return
        running[key] = scope.launch {
            try {
                fetch(key, obsFile, clipId, job, small, title, lengthMs)
            } finally {
                comingState.value = comingState.value - key
                running.remove(key)
            }
        }
    }

    fun cancel(obsFile: String, clipId: String) {
        running.remove("$obsFile|$clipId")?.cancel()
    }

    private fun say(key: String, words: String, fraction: Float? = null) {
        comingState.value = comingState.value + (key to Coming(words, fraction))
    }

    private suspend fun fetch(key: String, obsFile: String, clipId: String, job: VideoJob, small: Boolean, title: String, lengthMs: Long) {
        say(key, "Asking the PC")
        var ask = job.id
        val deadline = System.currentTimeMillis() + 60 * 60 * 1000
        while (true) {
            val res = Director.rpc("video.fetch", mapOf("job" to JsonPrimitive(job.id), "quality" to JsonPrimitive(if (small) "720" else "full")))
                ?: run { Director.toast("Connect to the PC first."); return }
            if (!res.ok()) {
                Director.toast(when (res["error"]?.jsonPrimitive?.content) {
                    "not_controller", "no_controller" -> "Only the controller can get video from the PC."
                    "not_ready" -> "The video isn't made yet."
                    "unknown_job" -> "The PC doesn't have this video any more. Extract it again."
                    else -> "Couldn't get the video. Try again."
                })
                return
            }
            val d = res.data() ?: return
            if (d["state"]?.jsonPrimitive?.content == "making") {
                // the PC makes the 720p copy first; wait for it, then ask again
                ask = d["job"]?.jsonPrimitive?.content ?: ask
                while (true) {
                    if (System.currentTimeMillis() > deadline) { Director.toast("The phone copy is taking too long. Try again later."); return }
                    val j = Booth.jobs.value.firstOrNull { it.id == ask }
                    when {
                        j == null -> say(key, "The PC is making a phone copy")
                        j.state == "done" -> break
                        j.state == "failed" || j.state == "cancelled" -> { Director.toast("The PC couldn't make the phone copy."); return }
                        j.state == "cutting" -> say(key, "Phone copy ${(j.progress * 100).toInt()}%", j.progress.toFloat())
                        else -> say(key, "The PC is making a phone copy")
                    }
                    delay(1500)
                }
                continue
            }
            val token = d["token"]?.jsonPrimitive?.content ?: return
            val port = d["port"]?.jsonPrimitive?.content?.toIntOrNull() ?: 4470
            val size = d["size"]?.jsonPrimitive?.longOrNull ?: -1
            val safe = obsFile.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9 _-]"), "_") + " " + clipId.take(12)
            val out = File(dir(), "$safe-${if (small) "720" else "full"}.mp4")
            if (!download(key, Director.pcAddress(), port, "/video/$token", out, size)) {
                Director.toast("The video didn't come whole. Try again.")
                return
            }
            val name = (title.ifBlank { "Clip" } + (if (small) "" else " (full)") + ".mp4").replace(Regex("[\\\\/:*?\"<>|]"), "_")
            say(key, "Saving to ${SavedFiles.where(SavedFiles.VIDEOS)}")
            val uri = SavedFiles.save(app, out, SavedFiles.VIDEOS, name, "video/mp4")
            // a video replaced by this one goes from the phone
            videosState.value[key]?.let { old -> if (old.path != out.path) remove(old, keepFile = false) }
            val v = PhoneVideo(obsFile, clipId, job.id, job.sig, if (small) "720" else "full", out.path, uri?.toString() ?: "", name,
                out.length(), System.currentTimeMillis(), lengthMs)
            videosState.value = videosState.value + (key to v)
            save()
            Director.toast(if (uri != null) "Saved to ${SavedFiles.where(SavedFiles.VIDEOS)}." else "On this phone. It couldn't be saved to your folder.")
            return
        }
    }

    /** Deletes a clip's video from the phone, and from OBS Director › Videos. */
    fun delete(key: String) {
        val v = videosState.value[key] ?: return
        remove(v, keepFile = false)
        videosState.value = videosState.value - key
        save()
    }

    /** Puts a new working copy in place of the clip's video (Clip Studio saves over it). */
    fun replace(key: String, newFile: File, lengthMs: Long) {
        val v = videosState.value[key] ?: return
        scope.launch {
            val target = File(v.path)
            withContext(Dispatchers.IO) { newFile.copyTo(target, overwrite = true) }
            SavedFiles.delete(app, v.savedUri)
            val uri = SavedFiles.save(app, target, SavedFiles.VIDEOS, v.name.ifBlank { target.name }, "video/mp4")
            videosState.value = videosState.value + (key to v.copy(savedUri = uri?.toString() ?: "", bytes = target.length(),
                savedAt = System.currentTimeMillis(), lengthMs = lengthMs))
            save()
        }
    }

    private fun remove(v: PhoneVideo, keepFile: Boolean) {
        if (!keepFile) File(v.path).delete()
        SavedFiles.delete(app, v.savedUri)
    }

    /** A plain GET from the PC's web port into [out], saying how far it is; true when it came whole. */
    private fun download(key: String, ip: String, port: Int, path: String, out: File, expected: Long): Boolean = runCatching {
        val part = File(out.path + ".part")
        java.net.Socket().use { sock ->
            sock.connect(java.net.InetSocketAddress(ip, port), 5000)
            sock.soTimeout = 30_000
            sock.getOutputStream().apply {
                write("GET $path HTTP/1.1\r\nHost: $ip:$port\r\nConnection: close\r\n\r\n".toByteArray())
                flush()
            }
            val input = java.io.BufferedInputStream(sock.getInputStream(), 1 shl 16)
            fun line(): String {
                val sb = StringBuilder()
                while (true) { val b = input.read(); if (b < 0 || b == '\n'.code) break; if (b != '\r'.code) sb.append(b.toChar()) }
                return sb.toString()
            }
            check(line().split(' ').getOrNull(1) == "200") { "not found" }
            var length = expected
            while (true) {
                val h = line()
                if (h.isEmpty()) break
                if (h.lowercase().startsWith("content-length:")) length = h.substringAfter(':').trim().toLongOrNull() ?: length
            }
            var got = 0L
            var lastSaid = 0L
            part.outputStream().use { o ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    o.write(buf, 0, n)
                    got += n
                    val now = System.currentTimeMillis()
                    if (now - lastSaid > 250) {
                        lastSaid = now
                        if (length > 0) say(key, "Coming to the phone · ${(got * 100 / length).toInt()}%", got.toFloat() / length)
                        else say(key, "Coming to the phone · ${got / 1_000_000} MB")
                    }
                }
            }
            check(length <= 0 || got == length) { "cut short" }
            out.delete()
            check(part.renameTo(out)) { "rename" }
        }
        true
    }.getOrElse {
        AppLog.w("video", "Video download failed: ${it.message}")
        File(out.path + ".part").delete()
        false
    }
}
