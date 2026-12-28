package dev.sharptalons.obsdirector.ui

import kotlinx.coroutines.withContext
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.NonCancellable
import android.content.Context
import dev.sharptalons.obsdirector.core.SubjectFinder
import dev.sharptalons.obsdirector.core.SubjectTrack.Box
import dev.sharptalons.obsdirector.core.SubjectTrack.Look
import dev.sharptalons.obsdirector.core.VideoPart
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The looking while a studio is open: partial answers, a video waiting for it, stopping, and nobody there. */
class StudioTrackingTest {
    private val parts = listOf(VideoPart("/a.mp4", 0, 2_000, 0))
    private val someone = listOf(Look(0, listOf(Box(0.4, 0.2, 0.2, 0.6))))

    private class Fake(override val available: Boolean = true) : PeopleFinder {
        val answer = CompletableDeferred<List<Look>>()
        var asked = 0
        var partial: (SubjectFinder.Found) -> Unit = {}
        override fun size(path: String) = 1920 to 1080
        override suspend fun kept(context: Context, path: String) = SubjectFinder.Found(emptyList(), emptyList())
        override suspend fun find(context: Context, path: String, need: List<LongRange>, progress: (Float) -> Unit, partial: (SubjectFinder.Found) -> Unit): SubjectFinder.Found {
            asked++; this.partial = partial
            progress(0.5f)
            return SubjectFinder.Found(answer.await(), need)
        }
    }

    /** an interface's stand-in is all these need of a context */
    private val context: Context = android.content.ContextWrapper(null)
    private fun tracking(f: Fake) = StudioTracking(context, CoroutineScope(Dispatchers.Unconfined), f)

    @Test fun aVideoWaitsForTheLookingAndTheCropFollowsAsFarAsItKnows() = runBlocking {
        val f = Fake(); val t = tracking(f)
        var why: String? = null
        val ready = async(Dispatchers.Unconfined) { t.ready(parts) { why = it } }
        yield()
        assertFalse(ready.isCompleted)
        f.partial(SubjectFinder.Found(someone, listOf(0L..1_000L)))
        while (t.track("/a.mp4", 0.5625, emptyList()) == null) Thread.sleep(10)
        assertNotNull(t.progress)
        f.answer.complete(someone)
        assertTrue(ready.await())
        assertNull(t.progress); assertNull(why)
        t.find(parts) { why = it }
        assertEquals("done once", 1, f.asked)
    }

    @Test fun nobodyThereSaysSoAndStoppingIsNoVideo() = runBlocking {
        val f = Fake(); val t = tracking(f)
        var why: String? = null
        t.find(parts) { why = it }
        f.answer.complete(listOf(Look(0, emptyList())))
        while (why == null) Thread.sleep(10)
        assertEquals(NOBODY, why)
        val g = Fake(); val u = tracking(g)
        val ready = async(Dispatchers.Unconfined) { u.ready(parts) {} }
        yield()
        u.stop()
        assertFalse(ready.await())
    }

    @Test fun aPhoneThatCantSaysSo() = runBlocking {
        val t = tracking(Fake(available = false))
        var why: String? = null
        assertFalse(t.ready(parts) { why = it })
        assertEquals(CANT_TRACK, why)
    }

    private fun throwing(e: Throwable): PeopleFinder = object : PeopleFinder by Fake() {
        override suspend fun find(context: Context, path: String, need: List<LongRange>, progress: (Float) -> Unit, partial: (SubjectFinder.Found) -> Unit): SubjectFinder.Found = throw e
    }

    @Test fun anythingThrownWhileLookingSaysSo() = runBlocking {
        for (e in listOf(OutOfMemoryError(), UnsatisfiedLinkError(), NoClassDefFoundError())) {
            val t = StudioTracking(context, CoroutineScope(Dispatchers.Unconfined + SupervisorJob()), throwing(e))
            var why: String? = null
            assertFalse(t.ready(parts) { why = it })
            assertEquals(e.javaClass.simpleName, LOOK_FAILED, why)
        }
    }

    /** A finding that was given up, but hasn't ended yet, writes nothing over the one that took its place. */
    @Test fun onlyTheFindingUnderWayWritesItsProgress() = runBlocking {
        val gates = listOf(CompletableDeferred<Unit>(), CompletableDeferred<Unit>())
        val told = java.util.concurrent.CopyOnWriteArrayList<(Float) -> Unit>()
        val f: PeopleFinder = object : PeopleFinder by Fake() {
            override suspend fun find(context: Context, path: String, need: List<LongRange>, progress: (Float) -> Unit, partial: (SubjectFinder.Found) -> Unit): SubjectFinder.Found {
                val n = told.size; told += progress
                withContext(NonCancellable) { gates[n].await() }
                return SubjectFinder.Found(emptyList(), need)
            }
        }
        val t = StudioTracking(context, CoroutineScope(Dispatchers.Unconfined), f)
        fun until(what: () -> Boolean) { val end = System.currentTimeMillis() + 5_000; while (!what()) { check(System.currentTimeMillis() < end); Thread.sleep(5) } }
        t.find(parts) {}
        until { told.size == 1 }
        t.find(listOf(VideoPart("/b.mp4", 0, 2_000, 0))) {}
        until { told.size == 2 }
        told[1](0.4f)
        assertEquals(40, t.progress)
        told[0](0.9f)
        assertEquals("the old one's progress", 40, t.progress)
        gates[0].complete(Unit)
        Thread.sleep(100)
        assertEquals("the old one's end", 40, t.progress)
        gates[1].complete(Unit)
        Unit
    }

    @Test fun aWaitingExportSaysWhyItStoppedOnce() = runBlocking {
        val f = Fake(); val t = tracking(f)
        val off = async(Dispatchers.Unconfined) { t.ready(parts) {} }
        yield(); t.stop()
        assertFalse(off.await())
        assertEquals(EXPORT_OFF, t.stoppedWhy(false))
        val changed = async(Dispatchers.Unconfined) { t.ready(parts) {} }
        yield(); t.find(listOf(VideoPart("/b.mp4", 0, 2_000, 0))) {}
        assertFalse(changed.await())
        assertEquals(EXPORT_CHANGED, t.stoppedWhy(true))
        t.stop()
        // a failure was said when it happened
        val u = tracking(Fake(available = false))
        assertFalse(u.ready(parts) {})
        assertNull(u.stoppedWhy(false))
    }

    @Test fun anEarlierFailureDoesNotHoldBackAVideoThatIsReady() = runBlocking {
        val f: PeopleFinder = object : PeopleFinder by Fake() {
            override suspend fun find(context: Context, path: String, need: List<LongRange>, progress: (Float) -> Unit, partial: (SubjectFinder.Found) -> Unit): SubjectFinder.Found {
                partial(SubjectFinder.Found(someone, listOf(0L..5_000L))); error("broke later")
            }
        }
        val t = StudioTracking(context, CoroutineScope(Dispatchers.Unconfined), f)
        assertFalse(t.ready(listOf(VideoPart("/a.mp4", 0, 9_000, 0))) {})
        assertTrue(t.ready(parts) {})
    }
}

/** A person chosen by a tap: the stretch is looked through again for them, and a video waits for that too. */
class StudioTrackingChosenTest {
    private val parts = listOf(dev.sharptalons.obsdirector.core.VideoPart("/a.mp4", 0, 2_000, 0))

    @Test fun aChosenPersonIsLookedForAgainOnceAndAVideoWaits() = runBlocking {
        val asked = ArrayList<List<LongRange>>()
        val gate = CompletableDeferred<Unit>()
        val f = object : PeopleFinder {
            override val available = true
            override fun size(path: String) = 1920 to 1080
            override suspend fun kept(context: Context, path: String) = SubjectFinder.Found(emptyList(), emptyList())
            override suspend fun find(context: Context, path: String, need: List<LongRange>, progress: (Float) -> Unit, partial: (SubjectFinder.Found) -> Unit) =
                SubjectFinder.Found(listOf(Look(0, listOf(Box(0.4, 0.2, 0.2, 0.6)))), need)
            override suspend fun again(context: Context, path: String, need: List<LongRange>, tap: dev.sharptalons.obsdirector.core.FollowTap,
                                       progress: (Float) -> Unit, partial: (SubjectFinder.Found) -> Unit): SubjectFinder.Found {
                asked += need; gate.await()
                return find(context, path, need, progress, partial)
            }
        }
        val t = StudioTracking(android.content.ContextWrapper(null), CoroutineScope(Dispatchers.Unconfined), f)
        val tap = listOf(dev.sharptalons.obsdirector.core.FollowTap("/a.mp4", 0, 0, 0.5, 0.5))
        val ready = async(Dispatchers.Unconfined) { t.ready(parts, tap) {} }
        val end = System.currentTimeMillis() + 5_000
        while (asked.isEmpty()) { check(System.currentTimeMillis() < end); Thread.sleep(5) }
        assertFalse(ready.isCompleted)
        gate.complete(Unit)
        assertTrue(ready.await())
        t.find(parts, tap) {}
        assertEquals("once", 1, asked.size)
    }
}
