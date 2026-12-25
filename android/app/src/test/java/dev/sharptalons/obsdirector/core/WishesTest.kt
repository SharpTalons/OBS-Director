package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What a "Download when ready" wish does with the PC's jobs: it takes only the cut it was asked for. */
class WishesTest {
    private val clip = Clip("a", 1_000, 9_000, note = "Sermon", skips = listOf(Skip(2_000, 3_000)))
    private val cut = VideoQueue.cut(clip)
    private val wish = PhoneVideos.Wanted("r.mkv", "a", true, "Sermon", 7_000, "720", cut = cut, mine = cut)
    private fun job(of: Clip, state: String = "done", created: Long = 1, id: String = "j", kind: String = "") =
        VideoJob(id, "r.mkv", "a", 1, of.note, "Ama", VideoQueue.signature(of), state, 0.0, "now", "", "", created, kind)

    private fun next(w: PhoneVideos.Wanted, mineNow: String?, vararg jobs: VideoJob) = Wishes.next(w, mineNow, jobs.toList())

    @Test fun theFinishedVideoOfTheCutAskedForIsFetched() {
        assertEquals(Wishes.Next.FETCH, next(wish, cut, job(clip)).first)
        assertEquals("a new name, note or tags make no difference", Wishes.Next.FETCH, next(wish, cut, job(clip.copy(note = "Grace"))).first)
        assertEquals("no job yet", Wishes.Next.WAIT, next(wish, cut).first)
        assertEquals(Wishes.Next.WAIT, next(wish, cut, job(clip, "cutting")).first)
        assertEquals("a phone copy is not the clip's video", Wishes.Next.WAIT, next(wish, cut, job(clip, kind = "phone")).first)
    }

    @Test fun aJobOfAnotherCutIsNeverFetched() {
        val other = clip.copy(endMs = 8_000)
        assertEquals(Wishes.Next.WAIT, next(wish, cut, job(other)).first)
        assertEquals("the one asked for, though an older one of another cut is done too", "j2",
            next(wish, cut, job(clip, id = "j2", created = 1), job(other, id = "j3", created = 2)).second?.id)
    }

    @Test fun aClipChangedAfterAskingKeepsTheWishButTakesNothing() {
        for (now in listOf(clip.copy(startMs = 2_000), clip.copy(endMs = 8_000), clip.copy(skips = emptyList())))
            assertEquals(Wishes.Next.CHANGED, next(wish, VideoQueue.cut(now), job(clip)).first)
    }

    @Test fun takenOffTheQueueTheWishGoesAndAFailedOneStays() {
        assertEquals(Wishes.Next.DROP, next(wish, cut, job(clip, "cancelled")).first)
        assertEquals(Wishes.Next.FAILED, next(wish, cut, job(clip, "failed")).first)
    }

    @Test fun theClipItIsForDeletedTheWishGoes() {
        assertNull(Wishes.check(wish, null))
        val queueOnly = wish.copy(mine = "")
        assertEquals("a booth clip this phone never had stays", queueOnly, Wishes.check(queueOnly, null))
    }

    /** A wish saved before the cut was kept takes the clip's present one; gone with its clip. */
    @Test fun anOldWishTakesTheClipsPresentCut() {
        val old = PhoneVideos.Wanted("r.mkv", "a", true, "Sermon", 7_000, "720")
        assertEquals(wish.copy(), Wishes.check(old, clip))
        assertNull(Wishes.check(old, null))
    }
}
