package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WaveformsTest {
    @get:Rule val temp = TemporaryFolder()
    private val dir by lazy { temp.newFolder("files") }
    private val random = java.util.Random(3)
    private val sound = FloatArray(1800) { random.nextFloat() }

    private fun session(id: String, at: Long, clips: List<Clip> = emptyList()) = Recording(id, at, durationMs = 180_000, session = true, clips = clips,
        segments = (0 until 3).map { AudioSeg("$id-00$it.aac", it * 60_000L, (it + 1) * 60_000L) })
        .also { r -> r.segments.forEach { File(dir, "sessions/${it.name}").apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1)) } } }

    private fun loud(read: MutableList<String>): (File) -> FloatArray? = { f ->
        read += f.name
        val i = f.name.substringAfterLast('-').removeSuffix(".aac").toInt()
        sound.copyOfRange(i * 600, (i + 1) * 600)
    }

    @Test fun `sessions with clips first, then newest first, and only those without loudness`() {
        val list = listOf(session("a", 1), session("b", 2, listOf(Clip("x", 0, 1000))), session("c", 3), session("d", 4).copy(envelope = listOf(1f)),
            session("e", 5).copy(live = true), Recording("old.mkv", 6, audioFile = "old.aac"))
        assertEquals(listOf("b", "c", "a"), Waveforms.wanted(list).map { it.file })
    }

    @Test fun `it is made piece by piece, stops at once, and carries on where it was`() {
        val read = mutableListOf<String>()
        var left = 2
        assertNull(Waveforms.make(dir, session("a", 1), loud(read)) { left-- > 0 })
        assertEquals(listOf("a-000.aac", "a-001.aac"), read)
        read.clear()
        val all = Waveforms.make(dir, session("a", 1), loud(read)) { true }!!
        assertEquals("what is done isn't done again", listOf("a-002.aac"), read)
        assertEquals(1800, all.size)
        assertArrayEquals(sound, all.toFloatArray(), 0.001f)
    }

    @Test fun `a piece given up part way is not counted, an unreadable one is left flat`() {
        var going = true
        assertNull(Waveforms.make(dir, session("a", 1), { going = false; null }) { going })
        val made = Waveforms.make(dir, session("a", 1), { null }) { true }!!
        assertEquals(1800, made.size)
        assertTrue(made.all { it == 0f })
    }

    @Test fun `an estimated clip is put where its own sound is, and only its place changes`() {
        val own = "a-x-123456.m4a"
        File(dir, "clipaudio").mkdirs(); File(dir, "clipaudio/$own").writeBytes(byteArrayOf(1))
        val estimated = Clip("x", 110_000, 130_000, unplaced = true, rebuilt = true, ownFile = own, ownFromMs = 100_000, ownToMs = 140_000,
            note = "kept", guessed = Rescue.GUESS)
        val of: (File) -> FloatArray? = { sound.copyOfRange(400, 800) }
        val c = Waveforms.place(dir, session("a", 1, listOf(estimated)), sound.asList(), of).clips.single()
        assertEquals(40_000, c.ownFromMs); assertEquals(80_000, c.ownToMs)
        assertEquals(50_000, c.startMs); assertEquals(70_000, c.endMs)
        assertEquals(false, c.unplaced); assertEquals("kept", c.note)
        // its times are from the PC: they stay, only where its copy lies is found
        val timed = Waveforms.place(dir, session("a", 1, listOf(estimated.copy(startMs = 52_000, endMs = 66_000, timed = true))), sound.asList(), of).clips.single()
        assertEquals(52_000, timed.startMs); assertEquals(40_000, timed.ownFromMs); assertEquals(false, timed.unplaced)
        // untrimmed, its times were only as good as the clocks: it follows its sound
        val clock = Waveforms.place(dir, session("a", 1, listOf(estimated.copy(timed = true))), sound.asList(), of).clips.single()
        assertEquals(50_000, clock.startMs); assertEquals(40_000, clock.ownFromMs)
    }
}
