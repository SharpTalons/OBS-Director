package dev.sharptalons.obsdirector.core

import kotlin.math.abs

/** One of the frame rates editors use: [num]/[den] frames a second, its timecode counting [nominal] a second. */
data class FrameRate(val num: Long, val den: Long, val nominal: Int) {
    val ntsc: Boolean get() = den != 1L
    val fps: Double get() = num.toDouble() / den

    /** the frame at [ms] of real time, so nothing drifts over a long recording */
    fun frame(ms: Long): Long = (ms.coerceAtLeast(0) * num + den * 500) / (den * 1000)

    /** [frame] as non-drop timecode */
    fun timecode(frame: Long): String {
        val s = frame / nominal
        return "%02d:%02d:%02d:%02d".format(java.util.Locale.US, s / 3600, (s / 60) % 60, s % 60, frame % nominal)
    }

    companion object {
        val DEFAULT = FrameRate(30, 1, 30)
        private val all = listOf(FrameRate(24000, 1001, 24), FrameRate(24, 1, 24), FrameRate(25, 1, 25), FrameRate(30000, 1001, 30), DEFAULT,
            FrameRate(50, 1, 50), FrameRate(60000, 1001, 60), FrameRate(60, 1, 60))

        /** the rate nearest [fps]; 30 when the PC hasn't told it */
        fun of(fps: Double?): FrameRate = if (fps == null || fps <= 0) DEFAULT else all.minBy { abs(it.fps - fps) }
    }
}

/**
 * The clip list of ONE OBS recording, for an editor: [recording] is its file name, [clips] the clips in that file's own
 * times, [lengthMs] how long it is, [video] its picture as the PC measured it (null: not known).
 */
class ClipListData(val recording: String, clips: List<Clip>, lengthMs: Long, val video: VideoInfo?, trueLengthMs: Long = 0) {
    val rate = FrameRate.of(video?.fps)
    /** the clips, none past the recording's end where the PC has told how long it is ([trueLengthMs]; 0: not known) */
    val clips: List<Clip> = if (trueLengthMs <= 0) clips else clips.filter { it.startMs < trueLengthMs }.map { c ->
        if (c.endMs <= trueLengthMs) c else c.copy(endMs = trueLengthMs,
            skips = c.skips.filter { it.fromMs < trueLengthMs }.map { Skip(it.fromMs, minOf(it.toMs, trueLengthMs)) })
    }
    val lengthMs: Long = if (trueLengthMs > 0) trueLengthMs else maxOf(lengthMs, clips.maxOfOrNull { it.endMs } ?: 0)
    val base: String get() = recording.substringBeforeLast('.')
}

/**
 * The files that mark a recording's video in an editor. None of them holds or changes any video: each lays a named marker
 * over every clip of the whole, untouched recording, and a "Leave out" marker over each part cut out of a clip.
 */
object Exporter {
    /** where the recording's file URL goes in a file the PC writes: it puts its own there */
    const val URL_TOKEN = "{{RECORDING_URL}}"

    private class Marker(val from: Long, val frames: Long, val name: String, val tags: String, val colour: String, val cut: Boolean)

    /** Without halves of a character (a name cut short by an older app or a keyboard), which no file can hold. */
    private fun whole(s: String): String = s.filterIndexed { i, ch ->
        when {
            ch.isHighSurrogate() -> i + 1 < s.length && s[i + 1].isLowSurrogate()
            ch.isLowSurrogate() -> i > 0 && s[i - 1].isHighSurrogate()
            else -> true
        }
    }

    private fun tagNames(c: Clip) = c.tags.map { whole(Tag.of(it)?.label ?: it) }

    private fun nameOf(c: Clip, i: Int) = whole(c.label).trim().replace(Regex("\\s+"), " ").ifBlank { "Clip ${c.number.takeIf { it > 0 } ?: (i + 1)}" }

    private fun markers(d: ClipListData): List<Marker> = d.clips.flatMapIndexed { i, c ->
        fun mark(from: Long, to: Long, name: String, tags: String, colour: String, cut: Boolean): Marker {
            val a = d.rate.frame(from)
            return Marker(a, maxOf(1, d.rate.frame(to) - a), name, tags, colour, cut)
        }
        val name = nameOf(c, i)
        listOf(mark(c.startMs, c.endMs, name, tagNames(c).joinToString(", "), c.tags.firstOrNull()?.let { Tag.of(it)?.resolve } ?: "Green", false)) +
            c.cleanSkips().map { mark(it.fromMs, it.toMs, "Leave out", "Cut out of $name", "Red", true) }
    }.sortedWith(compareBy({ it.from }, { it.cut }))

    /**
     * DaVinci Resolve: Timeline › Import › Timeline Markers from EDL, with the video on the timeline. Each clip is a marker
     * spanning its length, coloured by its first tag (green when untagged); what was cut out of it is red. An EDL has no
     * comment field for a marker, so the tags follow the name.
     */
    fun edl(d: ClipListData): String = buildString {
        append("TITLE: ").append(d.base).append('\n')
        append("FCM: NON-DROP FRAME\n")
        markers(d).forEachIndexed { i, m ->
            val a = d.rate.timecode(m.from); val b = d.rate.timecode(m.from + m.frames)
            val name = (if (m.cut || m.tags.isEmpty()) m.name else "${m.name} (${m.tags})").replace("|", "/")
            append('\n')
            append("%03d  001      V     C        %s %s %s %s  \n".format(java.util.Locale.US, i + 1, a, b, a, b))
            append(" |C:ResolveColor").append(m.colour).append(" |M:").append(name).append(" |D:").append(m.frames).append('\n')
        }
    }

    /** XML text and attribute values: the five that must be escaped, and no control characters XML can't hold. */
    private fun x(s: String): String = buildString {
        for (ch in s) when (ch) {
            '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;"); '"' -> append("&quot;"); '\'' -> append("&apos;")
            else -> if (ch >= ' ' && ch != '\uFFFE' && ch != '\uFFFF' || ch == '\n' || ch == '\t') append(ch)
        }
    }

    /** a file name as a relative URL, for a file shared from the phone: the editor asks to find the video */
    fun fileUrl(name: String): String = java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20")

    /**
     * Premiere Pro (and Resolve): Final Cut Pro 7 XML. One sequence with the whole recording and a marker spanning each clip.
     * [url] is where the recording is: [URL_TOKEN] for the PC to fill in, or its name.
     */
    fun xml(d: ClipListData, url: String = fileUrl(d.recording)): String {
        val rate = "<rate><timebase>${d.rate.nominal}</timebase><ntsc>${if (d.rate.ntsc) "TRUE" else "FALSE"}</ntsc></rate>"
        val length = maxOf(1, d.rate.frame(d.lengthMs))
        val w = d.video?.w ?: 1920; val h = d.video?.h ?: 1080
        val picture = "<samplecharacteristics>$rate<width>$w</width><height>$h</height><pixelaspectratio>square</pixelaspectratio></samplecharacteristics>"
        val name = x(d.recording)
        val file = "<file id=\"file-1\"><name>$name</name><pathurl>${x(url)}</pathurl>$rate<duration>$length</duration>" +
            "<media><video>$picture</video><audio><channelcount>2</channelcount></audio></media></file>"
        val links = "<link><linkclipref>clipitem-1</linkclipref><mediatype>video</mediatype><trackindex>1</trackindex><clipindex>1</clipindex></link>" +
            "<link><linkclipref>clipitem-2</linkclipref><mediatype>audio</mediatype><trackindex>1</trackindex><clipindex>1</clipindex></link>"
        fun item(id: Int, inner: String) = "<clipitem id=\"clipitem-$id\"><name>$name</name><duration>$length</duration>$rate" +
            "<start>0</start><end>$length</end><in>0</in><out>$length</out>$inner$links</clipitem>"
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE xmeml>\n<xmeml version=\"4\">\n<sequence id=\"sequence-1\">\n")
            append("<name>").append(x(d.base + " – marked")).append("</name>\n<duration>").append(length).append("</duration>\n").append(rate).append('\n')
            append("<timecode>").append(rate).append("<string>00:00:00:00</string><frame>0</frame><displayformat>NDF</displayformat></timecode>\n")
            append("<media>\n<video><format>").append(picture).append("</format><track>").append(item(1, file)).append("</track></video>\n")
            append("<audio><track>").append(item(2, "<file id=\"file-1\"/><sourcetrack><mediatype>audio</mediatype><trackindex>1</trackindex></sourcetrack>"))
            append("</track></audio>\n</media>\n")
            for (m in markers(d)) append("<marker><name>").append(x(m.name)).append("</name><comment>").append(x(m.tags)).append("</comment><in>")
                .append(m.from).append("</in><out>").append(m.from + m.frames).append("</out></marker>\n")
            append("</sequence>\n</xmeml>\n")
        }
    }

    /**
     * Final Cut Pro: FCPXML 1.9. A project whose one clip is the whole recording, with a marker spanning each clip; times are
     * fractions of a second on frame edges.
     */
    fun fcpxml(d: ClipListData, url: String = fileUrl(d.recording)): String {
        fun time(frames: Long) = if (frames == 0L) "0s" else "${frames * d.rate.den}/${d.rate.num}s"
        val length = maxOf(1, d.rate.frame(d.lengthMs))
        val w = d.video?.w ?: 1920; val h = d.video?.h ?: 1080
        val name = x(d.base)
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE fcpxml>\n<fcpxml version=\"1.9\">\n<resources>\n")
            append("<format id=\"r1\" frameDuration=\"${d.rate.den}/${d.rate.num}s\" width=\"$w\" height=\"$h\"/>\n")
            append("<asset id=\"r2\" name=\"$name\" start=\"0s\" duration=\"${time(length)}\" hasVideo=\"1\" format=\"r1\" hasAudio=\"1\" audioSources=\"1\" audioChannels=\"2\">")
            append("<media-rep kind=\"original-media\" src=\"${x(url)}\"/></asset>\n</resources>\n")
            append("<library><event name=\"OBS Director\"><project name=\"${x(d.base + " – marked")}\">\n")
            append("<sequence format=\"r1\" duration=\"${time(length)}\" tcStart=\"0s\" tcFormat=\"NDF\"><spine>\n")
            append("<asset-clip ref=\"r2\" offset=\"0s\" name=\"$name\" start=\"0s\" duration=\"${time(length)}\" format=\"r1\" tcFormat=\"NDF\">\n")
            for (m in markers(d)) {
                append("<marker start=\"${time(m.from)}\" duration=\"${time(m.frames)}\" value=\"${x(m.name)}\"")
                if (m.tags.isNotEmpty()) append(" note=\"${x(m.tags)}\"")
                append("/>\n")
            }
            append("</asset-clip>\n</spine></sequence>\n</project></event></library>\n</fcpxml>\n")
        }
    }

    fun csv(d: ClipListData): String = buildString {
        fun tc(ms: Long) = d.rate.timecode(d.rate.frame(ms))
        append("number,start,end,duration_s,tags,note,cut_out\n")
        d.clips.forEachIndexed { i, c ->
            append(c.number.takeIf { it > 0 } ?: (i + 1)).append(',').append(tc(c.startMs)).append(',').append(tc(c.endMs)).append(',')
                .append("%.1f".format(java.util.Locale.US, c.keptMs / 1000.0)).append(',')
                .append('"').append(tagNames(c).joinToString("; ").replace("\"", "\"\"")).append("\",")
                .append('"').append(whole(c.note).replace("\"", "\"\"")).append("\",")
                // the parts cut out of the middle, which the video leaves out
                .append('"').append(c.cleanSkips().joinToString("; ") { tc(it.fromMs) + "-" + tc(it.toMs) }).append("\"\n")
        }
    }

    /** Names, places in the recording and lengths, to paste in a message. */
    fun text(d: ClipListData): String = d.base + "\n" + d.clips.withIndex().joinToString("\n") { (i, c) ->
        val tags = tagNames(c).takeIf { it.isNotEmpty() }?.joinToString(", ", " [", "]") ?: ""
        "${Director.tc(c.startMs)} - ${Director.tc(c.endMs)}  (${Director.len(c.lengthMs)})  ${nameOf(c, i)}$tags"
    }
}
