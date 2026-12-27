package dev.sharptalons.obsdirector.ui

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
}
