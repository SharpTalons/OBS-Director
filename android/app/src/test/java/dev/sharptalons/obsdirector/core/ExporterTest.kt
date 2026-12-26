package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

/** The marker files an editor is given: the same frames in every one of them, at the recording's own frame rate. */
class ExporterTest {
    private val rec = "2026-12-20 10-00-00.mkv"
    private val clips = listOf(
        Clip("a", 312_000, 540_000, note = "Welcome & \"notices\" <1>", tags = listOf("key"), number = 1),
        Clip("b", 1_950_000, 4_210_000, number = 3, skips = listOf(Skip(2_000_000, 2_010_000))),
    )
    private fun data(fps: Double?, length: Long = 6_130_000) = ClipListData(rec, clips, length, fps?.let { VideoInfo(1280, 720, it) })

    private fun parse(xml: String): Element {
        val f = DocumentBuilderFactory.newInstance()
        return f.newDocumentBuilder().parse(xml.byteInputStream()).documentElement
    }
    private fun Element.all(tag: String): List<Element> = getElementsByTagName(tag).let { n -> (0 until n.length).map { n.item(it) as Element } }
    private fun Element.one(tag: String) = all(tag).first().textContent

    @Test fun theRecordingsRateIsTheNearestOneEditorsKnow() {
        for ((told, num, den) in listOf(Triple(23.976, 24000L, 1001L), Triple(24.0, 24L, 1L), Triple(25.0, 25L, 1L), Triple(29.97, 30000L, 1001L), Triple(30.0, 30L, 1L),
            Triple(50.0, 50L, 1L), Triple(59.94, 60000L, 1001L), Triple(60.0, 60L, 1L))) assertEquals("$told", num to den, FrameRate.of(told).let { it.num to it.den })
        assertEquals("unknown: 30", FrameRate.DEFAULT, FrameRate.of(null))
    }

    @Test fun framesAreCountedFromRealTimeSoNothingDriftsOverThreeHours() {
        val threeHours = 3 * 3_600_000L
        val ntsc = FrameRate.of(29.97)
        assertEquals(323_676L, ntsc.frame(threeHours))
        assertEquals("non-drop timecode counts 30 a second", "02:59:49:06", ntsc.timecode(ntsc.frame(threeHours)))
        assertEquals(647_353L, FrameRate.of(59.94).frame(threeHours))
        assertEquals("03:00:00:00", FrameRate.of(25.0).timecode(FrameRate.of(25.0).frame(threeHours)))
        val d = ClipListData(rec, listOf(Clip("z", threeHours, threeHours + 10_000, note = "End")), threeHours + 10_000, VideoInfo(1920, 1080, 29.97))
        assertTrue(Exporter.edl(d).contains("02:59:49:06 02:59:59:06"))
        assertTrue(Exporter.xml(d).contains("<in>323676</in>"))
        assertTrue(Exporter.fcpxml(d).contains("start=\"${323_676L * 1001}/30000s\""))
    }

    @Test fun theEdlMarksEachClipAndWhatWasCutOutOfIt() {
        val edl = Exporter.edl(data(30.0))
        assertTrue(edl.startsWith("TITLE: 2026-12-20 10-00-00\nFCM: NON-DROP FRAME\n"))
        assertTrue(edl.contains("00:05:12:00 00:09:00:00 00:05:12:00 00:09:00:00"))
        assertTrue(edl.contains("|C:ResolveColorYellow |M:Welcome & \"notices\" <1> (Key point) |D:6840"))
        assertTrue("no title: its number", edl.contains("|M:Clip 3 |D:"))
        assertTrue(edl.contains("|C:ResolveColorRed |M:Leave out |D:300"))
        assertEquals("in time order", 3, Regex("(?m)^00[123]  001").findAll(edl).count())
    }

    @Test fun premieresXmlIsOneTimelineWithTheWholeRecordingMarked() {
        val root = parse(Exporter.xml(data(29.97)))
        assertEquals("xmeml", root.tagName); assertEquals("4", root.getAttribute("version"))
        val sequences = root.all("sequence"); assertEquals("one timeline", 1, sequences.size)
        val s = sequences[0]
        assertEquals("2026-12-20 10-00-00 – marked", s.one("name"))
        assertEquals("30", s.one("timebase")); assertEquals("TRUE", s.one("ntsc"))
        assertEquals("1280", s.one("width")); assertEquals("720", s.one("height"))
        val items = s.all("clipitem"); assertEquals("the recording, picture and sound", 2, items.size)
        for (i in items) { assertEquals("0", i.one("start")); assertEquals(i.one("duration"), i.one("end")); assertEquals("0", i.one("in")) }
        assertEquals("2026-12-20%2010-00-00.mkv", s.one("pathurl"))
        val markers = s.all("marker")
        assertEquals(listOf("Welcome & \"notices\" <1>", "Clip 3", "Leave out"), markers.map { it.one("name") })
        assertEquals("Key point", markers[0].one("comment"))
        assertTrue("markers are the sequence's own", markers.all { it.parentNode === s })
        // what the PC writes holds its token for the file's place, untouched
        assertTrue(Exporter.xml(data(29.97), Exporter.URL_TOKEN).contains("<pathurl>{{RECORDING_URL}}</pathurl>"))
    }

    /** The rules of the FCPXML DTD that apply here: what each element must hold and name, and times on frame edges. */
    @Test fun finalCutsXmlHoldsTogether() {
        val root = parse(Exporter.fcpxml(data(29.97)))
        assertEquals("fcpxml", root.tagName); assertEquals("1.9", root.getAttribute("version"))
        val format = root.all("format").single(); val asset = root.all("asset").single()
        assertEquals("1001/30000s", format.getAttribute("frameDuration")); assertEquals("1280", format.getAttribute("width"))
        assertEquals(format.getAttribute("id"), asset.getAttribute("format"))
        assertEquals("original-media", asset.all("media-rep").single().getAttribute("kind"))
        val clip = root.all("asset-clip").single()
        assertEquals(asset.getAttribute("id"), clip.getAttribute("ref")); assertEquals("spine", (clip.parentNode as Element).tagName)
        assertEquals(asset.getAttribute("duration"), clip.getAttribute("duration"))
        val markers = root.all("marker")
        assertEquals(3, markers.size); assertTrue(markers.all { it.parentNode === clip })
        for (m in markers) for (a in listOf("start", "duration")) {
            val t = m.getAttribute(a); val (n, den) = t.removeSuffix("s").split('/').map { it.toLong() }
            assertEquals("$t on a frame edge", 0L, n % 1001); assertEquals(30000L, den)
        }
        assertEquals("Key point", markers[0].getAttribute("note")); assertEquals("Welcome & \"notices\" <1>", markers[0].getAttribute("value"))
    }

    @Test fun anUnknownPictureUsesThirtyAndControlCharactersNeverBreakAFile() {
        val d = ClipListData("a'b.mkv", listOf(Clip("c", 1_000, 2_000, note = "bell\u0007 and\nline")), 0, null)
        assertEquals(30, d.rate.nominal)
        assertEquals("the length reaches the last clip", 2_000L, d.lengthMs)
        parse(Exporter.xml(d)); parse(Exporter.fcpxml(d))
        assertFalse(Exporter.xml(d).contains('\u0007'))
        assertTrue(Exporter.csv(d).startsWith("number,start,end"))
        assertTrue(Exporter.text(d).startsWith("a'b\n"))
    }

    /** A recording split by OBS: a clip is listed with the file holding most of it, each part in that file's own times. */
    @Test fun eachFileOfASplitRecordingGetsItsOwnClips() {
        val r = Recording("session", 0, 200_000, session = true, obs = listOf(ObsSpan("one.mkv", 0, 100_000, 0), ObsSpan("two.mkv", 100_000, 200_000, 0)),
            clips = listOf(Clip("across", 90_000, 130_000, note = "Across", skips = listOf(Skip(95_000, 105_000))), Clip("later", 150_000, 160_000)))
        val two = r.forObsFile("two.mkv").clips
        assertEquals("most of it is in the second", emptyList<Clip>(), r.forObsFile("one.mkv").clips)
        val one = listOf(r.partIn("one.mkv", r.clips[0])!!)
        assertEquals(listOf(90_000L to 100_000L), one.map { it.startMs to it.endMs }); assertEquals(listOf(Skip(95_000, 100_000)), one[0].skips)
        assertEquals(listOf(0L to 30_000L, 50_000L to 60_000L), two.map { it.startMs to it.endMs }); assertEquals(listOf(Skip(0, 5_000)), two[0].skips)
        assertTrue(Exporter.text(ClipListData("two.mkv", two, 100_000, null)).let { it.startsWith("two\n") && it.contains("Across") })
    }

    @Test fun halfACharacterInANameIsDropped() {
        val half = "\uD83D"; val other = "\uDE00"
        val d = ClipListData(rec, listOf(Clip("a", 1_000, 2_000, note = "A${half}B${other}C \uD83D\uDE00", tags = listOf("t$half"))), 10_000, null)
        for (text in listOf(Exporter.edl(d), Exporter.csv(d), Exporter.text(d), Exporter.xml(d), Exporter.fcpxml(d)))
            assertEquals(text, String(text.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
        assertTrue(Exporter.text(d).contains("ABC \uD83D\uDE00"))
    }

    @Test fun aClipEndingPastTheRecordingIsCutToItsTrueLength() {
        val long = listOf(Clip("a", 5_000, 12_000, note = "A", skips = listOf(Skip(9_500, 11_000))))
        val d = ClipListData(rec, long, 12_000, null, trueLengthMs = 10_000)
        assertEquals(10_000, d.lengthMs)
        assertEquals(10_000, d.clips.single().endMs)
        assertEquals(listOf(Skip(9_500, 10_000)), d.clips.single().cleanSkips())
        assertEquals("not known: as it is", 12_000, ClipListData(rec, long, 12_000, null).clips.single().endMs)
    }

    @Test fun aGapInsideOneFileIsMarkedLeftOut() {
        val s = Recording("session-g", 0, 60_000, session = true, obs = listOf(ObsSpan(rec, 0, 20_000, 0), ObsSpan(rec, 30_000, 60_000, 45_000)),
            clips = listOf(Clip("a", 10_000, 40_000)))
        val c = ClipLists.of(listOf(s), rec).single()
        assertEquals(10_000, c.startMs); assertEquals(55_000, c.endMs)
        assertEquals(listOf(Skip(20_000, 45_000)), c.cleanSkips())
    }

    @Test fun aClipStillRunningAcrossTheUpdateIsNotLost() {
        // as 0.33.0 wrote running-clip.json
        val c = runningClipFrom("""{"session":"session-1","startMs":5000,"name":"Testimony","number":2,"chapter":true}""")
        assertEquals("session-1", c?.session); assertEquals(5_000L, c?.startMs)
    }
}
