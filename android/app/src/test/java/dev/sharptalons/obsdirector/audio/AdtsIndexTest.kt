package dev.sharptalons.obsdirector.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/** Times in a raw AAC file come from counting its frames: exact however long it is. */
class AdtsIndexTest {
    @get:Rule val temp = TemporaryFolder()

    /** [frames] frames, each holding its own number, of lengths that vary; [blocks] raw data blocks in frame i */
    private fun file(frames: Int, rate: Int = 48_000, name: String = "a.aac", blocks: (Int) -> Int = { 1 }): File {
        val out = temp.newFile(name)
        out.outputStream().buffered().use { o ->
            for (i in 0 until frames) {
                val payload = ByteArray(8 + i % 13).also { ByteBuffer.wrap(it).putInt(i) }
                val h = Adts.header(payload.size, rate, 2)
                h[6] = (h[6].toInt() or (blocks(i) - 1)).toByte()
                o.write(h); o.write(payload)
            }
        }
        return out
    }

    /** where frame [i] of [file] begins */
    private fun offset(i: Int) = (0 until i).sumOf { 7L + 8 + it % 13 }

    private fun number(f: AdtsIndex.Frame) = ByteBuffer.wrap(f.data, 0, 4).int

    private fun first(index: AdtsIndex, sample: Long) = index.open(sample).use { it.next() }

    @Test fun threeHoursAreCountedToTheSample() {
        val frames = 506_250 // three hours at 48 kHz
        val index = AdtsIndex.of(file(frames))!!
        assertEquals(48_000, index.rate)
        assertEquals(frames.toLong(), index.blocks)
        assertEquals(10_800_000L, index.lengthMs)
        for (at in listOf(0L, 1L, 1023L, 1024L, 63L * 1024, 64L * 1024, 100_000_000L, frames * 1024L - 1)) {
            val f = first(index, at)!!
            assertEquals("frame at sample $at", at / 1024, f.block)
            assertEquals((at / 1024).toInt(), number(f))
        }
        // an hour in, the time is exact: no rounding has added up
        assertEquals(3_600_000_000L, AdtsIndex.timeUs(168_750, 48_000))
        assertNull(first(index, frames * 1024L))
    }

    @Test fun framesAreGivenWithoutTheirHeadersOneAfterAnother() {
        val index = AdtsIndex.of(file(200))!!
        index.open(100L * 1024).use { w ->
            for (i in 100 until 200) {
                val f = w.next()!!
                assertEquals(i.toLong(), f.block)
                assertEquals(8 + i % 13, f.data.size)
                assertEquals(i, number(f))
            }
            assertNull(w.next())
        }
    }

    @Test fun otherRatesAndSeveralBlocksInAFrameCount() {
        val index = AdtsIndex.of(file(1_000, rate = 44_100, blocks = { if (it == 10) 3 else 1 }))!!
        assertEquals(44_100, index.rate)
        assertEquals(1_002L, index.blocks)
        assertEquals(1_002L * 1024 * 1000 / 44_100, index.lengthMs)
        assertEquals(13L, first(index, 13L * 1024)!!.block)
        assertEquals(11, number(first(index, 13L * 1024)!!))
        // a moment inside the frame of three is in that frame
        assertEquals(10, number(first(index, 12L * 1024)!!))
    }

    @Test fun aDamagedHeaderIsPassedOverAndTheTimeKept() {
        val f = file(500)
        RandomAccessFile(f, "rw").use { it.seek(offset(200)); it.write(byteArrayOf(0, 0, 0)) }
        val index = AdtsIndex.of(f)!!
        assertEquals(500L, index.blocks)
        assertEquals(201, number(first(index, 201L * 1024)!!))
        assertEquals(400, number(first(index, 400L * 1024)!!))
    }

    @Test fun aDamagedLengthAndAStretchOfRubbishDoNotStopIt() {
        val f = file(500)
        RandomAccessFile(f, "rw").use {
            it.seek(offset(100) + 4); it.write(0xFF) // the length now points into the middle of things
            it.seek(offset(300)); it.write(ByteArray((offset(303) - offset(300)).toInt()) { 0x55 })
        }
        val index = AdtsIndex.of(f)!!
        assertEquals(500.0, index.blocks.toDouble(), 1.0)
        assertEquals(450, number(first(index, 450L * 1024)!!))
    }

    @Test fun aHalfWrittenEndAndAFileThatIsNotOne() {
        val f = file(100)
        RandomAccessFile(f, "rw").use { it.setLength(f.length() - 3) }
        assertEquals(99L, AdtsIndex.of(f)!!.blocks)
        val m4a = temp.newFile("a.m4a").apply { writeBytes(byteArrayOf(0, 0, 0, 24) + "ftypisom".toByteArray() + ByteArray(4000)) }
        assertNull(AdtsIndex.of(m4a))
        val rubbish = temp.newFile("b.aac").apply { writeBytes(ByteArray(100_000) { (it * 31).toByte() }) }
        assertNull(AdtsIndex.of(rubbish))
        assertNull(AdtsIndex.of(temp.newFile("empty.aac")))
    }

    @Test fun aFileThatChangedIsReadAgain() {
        val f = file(100)
        assertEquals(100L, AdtsIndex.of(f)!!.blocks)
        f.appendBytes(f.readBytes())
        assertEquals(200L, AdtsIndex.of(f)!!.blocks)
        assertNotNull(AdtsIndex.of(f))
    }

    // ------------------------------------------------------------- where decoded sound goes

    /** the frames 0..[n] of a ramp, stereo, from input frame [from] */
    private fun ramp(from: Long, n: Int) = ShortArray(n * 2) { ((from + it / 2) % 20_000).toShort() }

    /** [frames] output frames from output frame [base], fed from a decoder that began at input frame [start] */
    private fun placed(inRate: Int, base: Long, frames: Int, start: Long): ShortArray {
        val out = ShortArray(frames * 2)
        val placer = Placer(inRate, 48_000, base)
        placer.start(start)
        var at = start
        while (placer.end < frames) {
            placer.feed(ramp(at, 1024), 1024) { first, pcm, n ->
                for (k in 0 until n) if (first + k in 0 until frames) { out[(first + k) * 2] = pcm[k * 2]; out[(first + k) * 2 + 1] = pcm[k * 2 + 1] }
            }
            at += 1024
        }
        return out
    }

    @Test fun piecesReadOneAfterAnotherJoinWithoutASampleMissingOrDoubled() {
        for (rate in listOf(48_000, 44_100)) {
            val whole = placed(rate, 0, 48_000, 0)
            // each piece read from a different frame before it, as a seek does
            val first = placed(rate, 0, 20_000, 0)
            val second = placed(rate, 20_000, 28_000, 9 * 1024L)
            assertArrayEquals("$rate", whole, first + second)
        }
    }

    @Test fun aTimeInMicrosecondsIsRoundedToItsSample() {
        // 21333 us is frame 1, not the sample before it
        assertEquals(1024L, Placer.sample(21_333, 48_000))
        assertEquals(1024L * 3, Placer.sample(AdtsIndex.timeUs(3, 48_000), 48_000))
        assertEquals(1024L * 999_999, Placer.sample(AdtsIndex.timeUs(999_999, 44_100), 44_100))
    }
}
