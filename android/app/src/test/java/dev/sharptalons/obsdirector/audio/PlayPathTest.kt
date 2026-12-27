package dev.sharptalons.obsdirector.audio

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Playing never waits for a waveform, and all waveforms are read in one place, one at a time. */
class PlayPathTest {
    private val io = CoroutineScope(Dispatchers.IO)

    @Test fun aPlayIsHandedItsFilesWhileEveryDefaultThreadDecodes() {
        val threads = maxOf(2, Runtime.getRuntime().availableProcessors())
        val started = CountDownLatch(threads)
        val release = CountDownLatch(1)
        val busy = CoroutineScope(Dispatchers.Default)
        repeat(threads) { busy.launch { started.countDown(); release.await() } }
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            PlayPath.mainForTests = Dispatchers.Unconfined
            val handed = CountDownLatch(1)
            PlayPath.start({ listOf("a.aac") }) { handed.countDown() }
            assertTrue("the player was not handed its files within 100 ms", handed.await(100, TimeUnit.MILLISECONDS))
        } finally { release.countDown(); PlayPath.mainForTests = null }
    }

    @Test fun oneDecodeAtATimeAndTheSameOneOnlyOnce() = runBlocking {
        val reader = Reader("t")
        val now = AtomicInteger(); val most = AtomicInteger(); val runs = AtomicInteger()
        fun work(): (() -> Boolean) -> Int = { _ ->
            most.accumulateAndGet(now.incrementAndGet(), ::maxOf); Thread.sleep(30); now.decrementAndGet(); runs.incrementAndGet()
        }
        val all = listOf("a", "b", "a", "c", "a").map { k -> io.async { reader.read(k, work = work()) } }
        all.forEach { it.await() }
        assertEquals(1, most.get())
        assertEquals(3, runs.get())
    }

    @Test fun whatIsOnScreenGoesFirst() = runBlocking {
        val reader = Reader("t")
        val order = java.util.Collections.synchronizedList(ArrayList<String>())
        val gate = CountDownLatch(1)
        val first = io.async { reader.read("gate") { gate.await(); order += "gate" } }
        Thread.sleep(30)
        val rest = io.async { reader.read("rest", screen = false) { order += "rest" } }
        Thread.sleep(30)
        val seen = io.async { reader.read("seen") { order += "seen" } }
        Thread.sleep(30)
        gate.countDown()
        first.await(); rest.await(); seen.await()
        assertEquals(listOf("gate", "seen", "rest"), order.toList())
    }

    @Test fun aReadNobodyLooksAtIsStopped() = runBlocking {
        val reader = Reader("t")
        val stopped = CountDownLatch(1)
        val job = io.launch {
            reader.read("a") { go -> try { while (go()) Thread.sleep(5) } finally { stopped.countDown() } }
        }
        Thread.sleep(50)
        job.cancel()
        assertTrue(stopped.await(1, TimeUnit.SECONDS))
        withTimeout(1000) { assertEquals(2, reader.read("b") { 2 }) }
    }

    @Test fun aStartingPlayPausesTheDecodeUntilSoundComes() = runBlocking {
        val reader = Reader("t")
        val steps = AtomicInteger()
        val job = io.launch { reader.read("a") { go -> while (go()) { steps.incrementAndGet(); Thread.sleep(2) } } }
        Thread.sleep(50)
        reader.hold()
        Thread.sleep(30)
        val at = steps.get()
        Thread.sleep(80)
        assertEquals("nothing is decoded while a play starts", at, steps.get())
        reader.release()
        Thread.sleep(60)
        assertTrue(steps.get() > at)
        job.cancel()
    }

    @Test fun aSlowPlayIsSaidOnceWithWhereTheTimeWent() {
        val t = PlayTiming()
        t.tap(1_000); t.finding(1_100); t.found(1_400)
        assertEquals("A play took 900 ms from tap to sound: waiting 100 ms, finding the files 300 ms, the player 500 ms.", t.sound(1_900))
        assertEquals(null, t.sound(2_500))
        t.tap(3_000); t.finding(3_001); t.found(3_010)
        assertEquals(null, t.sound(3_200))
    }

    /** a waveform cut short by a failed read isn't kept for good */
    @Test fun aShortWaveformIsReadAgainTheNextDay() {
        val day = 86_400_000L
        assertTrue(PeaksCache.usable(6_000, 60_000, 0, 9 * day))
        assertTrue(PeaksCache.usable(1_000, 60_000, 0, day - 1))
        org.junit.Assert.assertFalse(PeaksCache.usable(1_000, 60_000, 0, day))
    }
}
