package dev.sharptalons.obsdirector.core

import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/** A clip as the app's own log saw it: where it began in its session, and how long by the clock (null: can't be told). */
internal data class LogClip(val session: String, val startMs: Long, val lengthMs: Long?, val begunAt: Long, val endedAt: Long)

/**
 * What the app's log on the phone says about clips. A clip's start is in session time, as the list keeps it. Its length
 * is by the wall clock, which only holds while the session ran on without a break.
 */
internal class RescueLog(val clips: List<LogClip>, /** clip number to the note last saved on a clip of that number */ val notes: Map<Int, String>,
                         /** each session's minute marks: its time, and whether OBS was recording */ val alive: Map<String, List<Pair<Long, Boolean>>> = emptyMap()) {
    companion object {
        private val LINE = Regex("^(\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\.\\d{3}) \\w (\\w+): (.*)$")
        private val STARTED = Regex("^Clip started at (\\d+) s of (session-[\\d-]+)\\.$")
        private val ENDED = Regex("^Clip ended(?: by itself \\((\\w+)\\))?; it began at (\\d+) s\\.$")
        private val SESSION_ENDED = Regex("^Session (session-[\\d-]+) ended after (\\d+) s\\.$")
        private val ALL_DELETED = Regex("^\\d+ recordings? deleted$")
        private val AGED = Regex("^Deleting (.+?): no clips")
        private val NOTED = Regex("^Clip (\\d+) – (.+) saved$")
        private val ALIVE = Regex("session (session-[\\d-]+) \\((\\d+) s\\), recording (true|false)")

        private class Open(val session: String, val at: Long) { var broken: Long? = null }

        /** Reads logs/, the oldest file first, a line at a time. */
        fun read(dir: File): RescueLog {
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
            val open = HashMap<Long, Open>()
            val clips = ArrayList<LogClip>()
            val notes = HashMap<Int, String>()
            val alive = HashMap<String, ArrayList<Pair<Long, Boolean>>>()
            val ends = HashMap<String, Long>()
            val aged = HashSet<String>()
            var emptied = 0L
            for (name in listOf("log.3.txt", "log.2.txt", "log.1.txt", "log.txt")) {
                val file = File(File(dir, "logs"), name)
                if (!file.isFile) continue
                runCatching {
                    file.bufferedReader().useLines { lines ->
                        for (line in lines) {
                            val (stamp, tag, text) = LINE.matchEntire(line)?.destructured ?: continue
                            val at = runCatching { time.parse(stamp)!!.time }.getOrNull() ?: continue
                            when (tag) {
                                "alive" -> ALIVE.find(text)?.let { m ->
                                    alive.getOrPut(m.groupValues[1]) { ArrayList() } += m.groupValues[2].toLong() * 1000 to (m.groupValues[3] == "true")
                                }
                                "clip" -> STARTED.matchEntire(text)?.let { open[it.groupValues[1].toLong()] = Open(it.groupValues[2], at) }
                                    ?: ENDED.matchEntire(text)?.let { m ->
                                        val began = m.groupValues[2].toLong()
                                        val o = open.remove(began) ?: return@let
                                        val broken = o.broken
                                        // ended by the dropped link: it ran until the drop
                                        val length = if (broken == null) at - o.at else if (m.groupValues[1] == "net") broken - o.at else null
                                        clips += LogClip(o.session, began * 1000, length?.takeIf { it >= 0 }, o.at, at)
                                    }
                                // the session's time stands still while nothing comes in
                                "link" -> if (text.startsWith("Connection to the PC lost")) open.values.forEach { it.broken = it.broken ?: at }
                                "audio" -> if (text == "Listening turned off.") open.values.forEach { it.broken = it.broken ?: at }
                                // a clip still open when the app went was never ended
                                "app" -> if (text.startsWith("Started.")) open.clear()
                                "session" -> SESSION_ENDED.matchEntire(text)?.let { ends[it.groupValues[1]] = it.groupValues[2].toLong() * 1000 }
                                "store" -> AGED.find(text)?.let { aged += it.groupValues[1] }
                                "toast" -> if (ALL_DELETED.matches(text)) emptied = at
                                    else NOTED.matchEntire(text)?.let { notes[it.groupValues[1].toInt()] = it.groupValues[2] }
                            }
                        }
                    }
                }.onFailure { AppLog.w("rescue", "Couldn't read $name: ${it.message}") }
            }
            return RescueLog(clips.filter { it.begunAt > emptied && it.session !in aged }.map { c ->
                val end = ends[c.session]
                if (end != null && c.lengthMs != null && c.startMs + c.lengthMs > end + 3000) c.copy(lengthMs = null) else c
            }, notes, alive)
        }
    }
}
