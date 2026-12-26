package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlanceTest {
    private val gb = 1L shl 30
    private fun facts(lost: Boolean = false, stream: Boolean = true, dropsMin: Int? = 3, disk: Double? = 41.0, free: Long = 18 * gb) =
        monitorFacts(FactsIn(lost, stream, 4_811_000, 7, dropsMin, 100, disk, 2, free, 128 * gb))

    @Test fun factsFineAreWhiteAndOpenTheirGroup() {
        val f = facts()
        assertEquals(listOf("Stream", "Dropped", "PC disk", "This phone"), f.map { it.label })
        assertEquals(listOf("1:20:11", "7", "41 h", "18 GB"), f.map { it.value })
        assertTrue(f.all { it.look == Look.FINE && it.words == null })
        assertEquals(listOf("stream", "stream", "pc", "phone"), f.map { it.group })
    }

    @Test fun factsUseTodaysLimits() {
        // dropped: over the alert level in the last minute, not any frame ever
        assertEquals(Look.FINE, facts(dropsMin = 100)[1].look)
        assertEquals(Look.AMBER, facts(dropsMin = 101)[1].look)
        assertEquals("101 last minute", facts(dropsMin = 101)[1].words)
        // disk: under the hours chosen in Settings
        assertEquals(Look.AMBER, facts(disk = 1.5)[2].look)
        assertEquals("1.5 h", facts(disk = 1.5)[2].value)
        assertEquals(Look.FINE, facts(disk = 2.0)[2].look)
        // phone: amber under 1 GB, red under 300 MB
        assertEquals(Look.AMBER, facts(free = 900L shl 20)[3].look)
        assertEquals(Look.RED, facts(free = 200L shl 20)[3].look)
        assertEquals("Almost full", facts(free = 200L shl 20)[3].words)
    }

    @Test fun lostMakesThePcFactsQuietButNotThePhone() {
        val f = facts(lost = true, dropsMin = 500, free = 200L shl 20)
        assertEquals(Look.QUIET, f[0].look); assertEquals(Look.QUIET, f[1].look); assertEquals(Look.QUIET, f[2].look)
        assertNull(f[1].words)
        assertEquals(Look.RED, f[3].look)
    }

    @Test fun offAirSaysSo() {
        val f = facts(stream = false, dropsMin = null)
        assertEquals("Off air", f[0].value); assertEquals("–", f[1].value)
    }

    private fun health(
        stream: Boolean = true, dropsMin: Int? = 0, congestion: Double = 0.0, cpu: Double = 18.0, render: Long = 0, encode: Long = 0,
        disk: Double? = 41.0, latency: Int = 24, dropouts: Int = 0, plugin: String = "0.30.0", connected: Boolean = true, lost: Boolean = false, free: Long = Long.MAX_VALUE,
    ) = streamVerdict(HealthIn(connected, lost, stream, 4_811_000, 0, 1000, dropsMin, 100, congestion, cpu, render, encode, disk, 2, latency, dropouts, plugin, "0.30.0", free))

    @Test fun verdictFine() {
        val v = health()
        assertEquals("Everything looks fine", v.title)
        assertEquals("Live for 1:20:11, nothing dropped", v.line)
        assertTrue(v.problems.isEmpty())
    }

    @Test fun verdictWorstFirst() {
        val v = health(dropsMin = 412, congestion = 0.7, cpu = 80.0)
        assertEquals(Look.RED, v.look)
        assertEquals("The stream's connection is congested", v.title)
        assertEquals(listOf("congestion", "dropped", "cpu"), v.problems.map { it.row })
        assertEquals(Look.AMBER, v.lookOf("dropped"))
        assertEquals(Look.FINE, v.lookOf("disk"))
        assertEquals("drops", v.problems.first { it.row == "dropped" }.alertId)
    }

    @Test fun verdictEachLimit() {
        assertEquals("The stream is dropping frames", health(dropsMin = 101).title)
        assertTrue(health(dropsMin = 100).problems.isEmpty())
        assertEquals(Look.AMBER, health(congestion = 0.2).look)
        assertEquals("The PC's processor is busy", health(cpu = 70.0).title)
        assertTrue(health(cpu = 69.0).problems.isEmpty())
        assertEquals("render", health(render = 3).problems.single().row)
        assertEquals("encoder", health(encode = 1).problems.single().row)
        assertEquals("disk", health(disk = 1.0).problems.single().row)
        assertEquals("This phone's Wi-Fi is weak", health(latency = 200).title)
        assertEquals(Look.RED, health(dropouts = 4).look)
        assertEquals("versions", health(plugin = "0.29.0").problems.single().row)
        assertTrue(health(plugin = "").problems.isEmpty())
        assertEquals("space", health(free = 500L shl 20).problems.single().row)
    }

    @Test fun verdictQuietStates() {
        assertEquals("Off air", health(stream = false, dropsMin = null).title)
        assertTrue(health(stream = false).quiet)
        // off air but the PC struggles: the problem still shows
        assertEquals("The PC's processor is busy", health(stream = false, cpu = 90.0).title)
        assertEquals("Not connected", health(connected = false).title)
        val lost = health(connected = false, lost = true, dropsMin = 999)
        assertEquals("No connection to the PC", lost.title)
        assertTrue(lost.problems.isEmpty())
    }

    private fun dock(
        running: Boolean = false, still: Int = 0, undo: Boolean = false, note: Boolean = false, saved: String? = null,
        connected: Boolean = true, lost: Boolean = false, closed: Boolean = false, session: Boolean = true,
    ) = dockLine(DockIn(running, still, "Clip 5", "11:25:58", undo, note, saved, connected, lost, "Booth", closed, session))

    @Test fun dockLinesInOrder() {
        assertEquals(DockLine("Clip 5 starts at your tap", null), dock())
        assertEquals(DockLine("Clip 5 started at 11:25:58", DockAction.CANCEL), dock(running = true))
        assertEquals(DockAction.KEEP_GOING, dock(running = true, still = 12).action)
        assertEquals("Still clipping? 12 min so far", dock(running = true, still = 12).text)
        assertTrue(dock(running = true, still = 12).amber)
        assertEquals(DockLine("Clip cancelled", DockAction.UNDO), dock(undo = true, saved = "Clip cancelled. Nothing saved."))
        assertEquals(DockLine("Clip 4 saved, 0:42 long", DockAction.ADD_NOTE), dock(note = true, saved = "Clip 4 saved, 0:42 long"))
        assertEquals(DockLine("Clip 4 saved", null), dock(saved = "Clip 4 saved"))
        assertEquals("No connection to Booth. Your clips are safe here.", dock(connected = false, lost = true).text)
        assertEquals("Not connected. Clips start once this phone is connected.", dock(connected = false).text)
        assertEquals("OBS is closed. Clipping comes back when OBS opens.", dock(closed = true).text)
        assertEquals("Waiting for OBS", dock(session = false).text)
        // a running clip carries on and says so even when the connection drops
        assertEquals(DockAction.CANCEL, dock(running = true, lost = true, connected = false).action)
    }

    @Test fun stageLines() {
        assertEquals("4 clips so far · last one saved 0:42", stageLine(false, 0, "", null, null, 4, "0:42"))
        assertEquals("1 clip so far", stageLine(false, 0, "", null, null, 1, null))
        assertEquals("Clip 5 started 11:25:58", stageLine(true, 0, "Clip 5 started 11:25:58", null, null, 4, "0:42"))
        assertEquals("Still clipping? 11 min so far", stageLine(true, 11, "x", null, null, 4, null))
        assertEquals("0:42 saved · note it later in Recordings", stageLine(false, 0, "", "0:42", "Clip 5 saved, 0:42 long", 5, "0:42"))
        assertEquals("Clip cancelled. Nothing saved.", stageLine(false, 0, "", null, "Clip cancelled. Nothing saved.", 4, null))
    }

    @Test fun stripMarksCoverTheLastTenMinutes() {
        val now = 3_600_000L; val w = 600_000L
        val clips = listOf(Clip("a", 0, 60_000, number = 1), Clip("b", now - 300_000, now - 240_000, number = 2), Clip("c", now - 620_000, now - 590_000, number = 3))
        val m = stripMarks(clips, now - 42_000, now, w, 4)
        assertEquals(listOf("b", "c", "running"), m.map { it.id })
        assertEquals(0.5f, m[0].from, 0.001f); assertEquals(0.6f, m[0].to, 0.001f)
        assertEquals(0f, m[1].from, 0.001f)
        assertTrue(m[2].running); assertEquals(1f, m[2].to, 0.001f); assertEquals(4, m[2].number)
        assertEquals("b", stripHit(m, 0.55f, 0.02f)?.id)
        assertEquals("b", stripHit(m, 0.61f, 0.02f)?.id)
        assertNull(stripHit(m, 0.8f, 0.02f))
        // the running clip isn't played from the strip
        assertNull(stripHit(m, 0.99f, 0.0f))
    }

    @Test fun settingsSearchFindsAndLights() {
        val all = listOf(
            SettingWords("listening/test", "Listening", "Play a test sound", "Play"),
            SettingWords("rec/sync", "Recording and stream", "Save sound to this phone", "Every recording"),
            SettingWords("phone/touch", "This phone", "Touch sound", "50%", "tap"),
            SettingWords("clips/remind", "Clips", "Ask \"Still clipping?\" after", "10 min"),
        )
        val hits = searchSettings(all, "sound")
        assertEquals(listOf("listening/test", "rec/sync", "phone/touch"), hits.map { it.s.id })
        assertEquals(listOf(12..16), hits[0].inLabel)
        assertEquals(listOf("phone/touch"), searchSettings(all, "TAP").map { it.s.id })
        assertEquals(listOf("clips/remind"), searchSettings(all, "clips 10").map { it.s.id })
        assertTrue(searchSettings(all, "   ").isEmpty())
        assertTrue(searchSettings(all, "nothing like it").isEmpty())
        assertEquals(listOf(0..1, 3..4), ranges("aa aa", listOf("aa")))
    }

    @Test fun storageByKindAddsUp() {
        val k = storageByKind(StoreSizes(videos = 4_200_000_000, sessions = 1_500_000_000, clips = 210_000_000, studio = 190_000_000, lists = 12_000), 30)
        assertEquals(listOf("videos", "sessions", "clips", "studio", "lists"), k.map { it.id })
        assertEquals(1f, k.sumOf { it.share.toDouble() }.toFloat(), 0.0001f)
        assertEquals("Full session sound, deleted after 30 days", k[1].line)
        assertEquals("Full session sound, kept until you delete it", storageByKind(StoreSizes(0, 1, 0, 0, 0), 0)[1].line)
        assertTrue(storageByKind(StoreSizes(0, 0, 0, 0, 0), 30).all { it.share == 0f })
        // one way of counting on the Files page, the same as the free space under its bar (and the rest of the app)
        assertEquals(bytesText(4_200_000_000), sizeWords(4_200_000_000)); assertEquals("3.9 GB", sizeWords(4_200_000_000))
        assertEquals("200 MB", sizeWords(210_000_000)); assertEquals("11 KB", sizeWords(12_000)); assertEquals("Empty", sizeWords(0))
        assertFalse(bytesText(18 * gb).contains("."))
    }

    @Test fun endIsIgnoredJustAfterTheSameKeyStarted() {
        assertTrue(endTooSoon(10_000, 10_000)); assertTrue(endTooSoon(10_000, 10_699))
        assertFalse(endTooSoon(10_000, 10_700)); assertFalse(endTooSoon(0, 5)); assertFalse(endTooSoon(10_000, 9_000))
    }

    @Test fun wifiIsNotJudgedBeforeItIsMeasured() {
        assertFalse(wifiKnown(0, false)); assertFalse(wifiKnown(24, true)); assertTrue(wifiKnown(24, false))
        // no sound has run on this connection yet: no Wi-Fi verdict at all, rather than "fine"
        assertTrue(health(latency = 0).problems.none { it.group == "phone" && it.row == "wifi" })
        // dropouts are the Wi-Fi's problem, and the dropouts row takes its colour (no separate unreachable "Sound dropped out")
        val v = health(dropouts = 1)
        assertEquals(listOf("wifi"), v.problems.map { it.row })
        assertEquals("This phone's Wi-Fi is weak", v.title)
    }

    @Test fun hugeDiskHoursSayHundredPlus() {
        assertEquals("100+ h", hoursText(2559.0)); assertEquals("100 h", hoursText(100.0)); assertEquals("41 h", hoursText(41.2)); assertEquals("1.5 h", hoursText(1.5))
        assertEquals("100+ h", facts(disk = 2559.0)[2].value)
    }

    @Test fun envelopeRangeReadsOnlyThePartShown() {
        assertEquals(1200..7200, envelopeRange(120_000, 720_000, 7201))
        assertEquals(0..50, envelopeRange(-5_000, 5_000, 7201))
        assertEquals(10..19, envelopeRange(1_000, 9_999_999, 20))
        assertTrue(envelopeRange(0, 1000, 0).isEmpty())
        assertTrue(envelopeRange(5000, 1000, 100).isEmpty())
    }

    @Test fun obsClosedShowsNoStaleStreamOrPcFigures() {
        // OBS closed after a stream: the last stream time, drops and disk are not shown as if live
        val f = monitorFacts(FactsIn(false, true, 4_811_000, 7, 500, 100, 1.0, 2, 18 * gb, 128 * gb, obsClosed = true))
        assertEquals(listOf("–", "–", "–", "18 GB"), f.map { it.value })
        assertTrue(f.take(3).all { it.look == Look.FINE && it.words == null })
        assertEquals(listOf("stream", "stream", "pc", "phone"), f.map { it.group })
        // the phone's own room still counts
        assertEquals(Look.RED, monitorFacts(FactsIn(false, true, 1, 0, 0, 100, 1.0, 2, 200L shl 20, 128 * gb, obsClosed = true))[3].look)
        // Stream and PC: no verdict from OBS's old figures, only this phone's
        val v = streamVerdict(HealthIn(true, false, true, 4_811_000, 400, 1000, 500, 100, 0.9, 95.0, 3, 3, 1.0, 2, 20, 0, "0.30.0", "0.30.0", obsClosed = true))
        assertEquals("OBS is closed", v.title); assertTrue(v.quiet); assertTrue(v.problems.isEmpty())
        val low = streamVerdict(HealthIn(true, false, true, 4_811_000, 400, 1000, 500, 100, 0.9, 95.0, 3, 3, 1.0, 2, 20, 0, "0.30.0", "0.30.0", 200L shl 20, obsClosed = true))
        assertEquals(listOf("space"), low.problems.map { it.row })
    }

    @Test fun aStartRightAfterEndIsTheSameDoubleTap() {
        // End at 10 s: a Start from the same place within 700 ms is ignored, after that it starts a clip
        assertTrue(startTooSoon(10_000, 10_000)); assertTrue(startTooSoon(10_000, 10_699))
        assertFalse(startTooSoon(10_000, 10_700)); assertFalse(startTooSoon(0, 5)); assertFalse(startTooSoon(10_000, 9_000))
    }

    @Test fun aSecondClipThatWithinASecondIsIgnored() {
        assertTrue(clipThatTooSoon(10_000, 10_000)); assertTrue(clipThatTooSoon(10_000, 10_999))
        assertFalse(clipThatTooSoon(10_000, 11_000)); assertFalse(clipThatTooSoon(0, 300)); assertFalse(clipThatTooSoon(10_000, 9_000))
    }

    @Test fun beforeOBSIsHeardItsFiguresAreUnknown() {
        val f = monitorFacts(FactsIn(false, false, 0, 0, null, 100, 41.0, 2, 18 * gb, 128 * gb, known = false))
        assertEquals(listOf("–", "–", "–", "18 GB"), f.map { it.value })
        assertTrue(f.take(3).all { it.look == Look.FINE && it.words == null })
    }

    private val idle = "OBS isn't recording. A clip now is sound only, with no video."
    private val paused = "The recording is paused. A clip now is sound only until it goes on."

    @Test fun `a clip that would have no video is known only from OBS's own word`() {
        assertEquals(NoVideo.NOT_RECORDING, noVideo(true, false, true, false, false))
        assertEquals(NoVideo.PAUSED, noVideo(true, false, true, true, true))
        assertNull(noVideo(true, false, true, true, false))
        // before the first status, with OBS closed, or without a connection nothing is said
        assertNull(noVideo(true, false, false, false, false))
        assertNull(noVideo(true, true, true, false, false))
        assertNull(noVideo(false, false, true, false, false))
    }

    private fun dockNo(why: NoVideo?, running: Boolean = false, still: Int = 0, saved: String? = null, note: Boolean = false, undo: Boolean = false,
                       connected: Boolean = true, lost: Boolean = false, closed: Boolean = false, session: Boolean = true) =
        dockLine(DockIn(running, still, "Clip 5", "11:25:58", undo, note, saved, connected, lost, "Booth", closed, session, why))

    @Test fun `the dock says a clip now is sound only`() {
        assertEquals(DockLine(idle, null, amber = true), dockNo(NoVideo.NOT_RECORDING))
        assertEquals(DockLine(paused, null, amber = true), dockNo(NoVideo.PAUSED))
        assertEquals(DockLine("Clip 5 · sound only, OBS isn't recording", DockAction.CANCEL, amber = true), dockNo(NoVideo.NOT_RECORDING, running = true))
        assertEquals(DockLine("Clip 5 · sound only, the recording is paused", DockAction.CANCEL, amber = true), dockNo(NoVideo.PAUSED, running = true))
        // recording again: back to when it started
        assertEquals(DockLine("Clip 5 started at 11:25:58", DockAction.CANCEL), dockNo(null, running = true))
    }

    @Test fun `the other lines still come first`() {
        val why = NoVideo.NOT_RECORDING
        assertEquals("Still clipping? 12 min so far", dockNo(why, running = true, still = 12).text)
        assertEquals("Clip cancelled", dockNo(why, undo = true).text)
        assertEquals("Clip 4 saved", dockNo(why, note = true, saved = "Clip 4 saved").text)
        assertEquals("Clip 4 saved", dockNo(why, saved = "Clip 4 saved").text)
        assertEquals("No connection to Booth. Your clips are safe here.", dockNo(why, connected = false, lost = true).text)
        assertEquals("Not connected. Clips start once this phone is connected.", dockNo(why, connected = false).text)
        assertEquals("OBS is closed. Clipping comes back when OBS opens.", dockNo(why, closed = true).text)
        assertEquals("Waiting for OBS", dockNo(why, session = false).text)
    }

    @Test fun `Stage mode says the same`() {
        fun line(why: NoVideo?, running: Boolean = false, still: Int = 0, saved: String? = null) =
            stageLine(running, still, "Clip 5 started 11:25:58", null, saved, 4, "0:42", why, "Clip 5")
        assertEquals(idle, line(NoVideo.NOT_RECORDING))
        assertEquals(paused, line(NoVideo.PAUSED))
        assertEquals("Clip 5 · sound only, OBS isn't recording", line(NoVideo.NOT_RECORDING, running = true))
        assertEquals("Clip 5 · sound only, the recording is paused", line(NoVideo.PAUSED, running = true))
        assertEquals("Still clipping? 11 min so far", line(NoVideo.PAUSED, running = true, still = 11))
        assertEquals("Clip cancelled. Nothing saved.", line(NoVideo.PAUSED, saved = "Clip cancelled. Nothing saved."))
        assertEquals("Clip 5 started 11:25:58", line(null, running = true))
    }
}
