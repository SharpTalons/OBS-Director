package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ObsSpan
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.Skip
import dev.sharptalons.obsdirector.core.VideoPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerTimesTest {
    private val obs = "2026-12-20 10-00-00.mkv"
    // a clip of the recording's 100..200 s with 120..130 s cut out: 90 s kept
    private val clip = Clip("c", 100_000, 200_000, skips = listOf(Skip(120_000, 130_000)))
    private val rec = Recording("2026-12-20 10-00-00", 0, 3_600_000, session = true, obs = listOf(ObsSpan(obs, 0, 3_600_000, 0)), clips = listOf(clip))
    private val skips = listOf(120_000L to 130_000L)
    // the PC's video of it: 5 s of extra time, the kept parts, 5 s of extra time at the end (100 s in all)
    private val plain = listOf(VideoPart("v", 0, 5_000), VideoPart("v", 5_000, 25_000, 100_000), VideoPart("v", 25_000, 95_000, 130_000), VideoPart("v", 95_000, 100_000))
    // the same after Clip Studio took 150..160 s out of the video
    private val studio = listOf(VideoPart("v", 5_000, 25_000, 100_000), VideoPart("v", 25_000, 45_000, 130_000), VideoPart("v", 55_000, 95_000, 160_000))

    @Test fun keptTimesLeaveTheCutOutOut() {
        assertEquals(90_000L, PlayerTimes.length(100_000, 200_000, skips))
        assertEquals(0L, PlayerTimes.kept(100_000, 100_000, 200_000, skips))
        assertEquals(20_000L, PlayerTimes.kept(125_000, 100_000, 200_000, skips))   // inside the cut-out: where it ends
        assertEquals(31_000L, PlayerTimes.kept(141_000, 100_000, 200_000, skips))
        assertEquals(141_000L, PlayerTimes.moment(31_000, 100_000, 200_000, skips))
        assertEquals(130_000L, PlayerTimes.moment(20_000, 100_000, 200_000, skips))
        assertEquals(119_000L, PlayerTimes.moment(19_000, 100_000, 200_000, skips))
        assertEquals(200_000L, PlayerTimes.moment(999_000, 100_000, 200_000, skips))
        for (k in listOf(0L, 5_000, 19_999, 20_000, 45_000, 90_000)) assertEquals(k, PlayerTimes.kept(PlayerTimes.moment(k, 100_000, 200_000, skips), 100_000, 200_000, skips))
    }

    @Test fun soundToVideoGoesThroughTheRecording() {
        // 41 s into the clip by the clock is 31 s of what it keeps, 36 s into the video (5 s of extra time first)
        assertEquals(36_000L, PlayerTimes.videoAt(141_000, rec, clip, obs, plain, 100_000))
        assertEquals(5_000L, PlayerTimes.videoAt(100_000, rec, clip, obs, plain, 100_000))
        assertEquals(24_000L, PlayerTimes.videoAt(119_000, rec, clip, obs, plain, 100_000))
    }

    @Test fun videoToSoundIsTheOpposite() {
        assertEquals(141_000L, PlayerTimes.soundAt(36_000, rec, clip, obs, plain))
        for (t in listOf(100_000L, 110_000, 119_000, 130_000, 150_000, 190_000)) assertEquals(t, PlayerTimes.soundAt(PlayerTimes.videoAt(t, rec, clip, obs, plain, 100_000), rec, clip, obs, plain))
        // the extra time at the ends stands for the clip's ends
        assertEquals(100_000L, PlayerTimes.soundAt(2_000, rec, clip, obs, plain))
        assertEquals(199_900L, PlayerTimes.soundAt(97_000, rec, clip, obs, plain))
    }

    @Test fun partsTakenOutOfTheVideo() {
        // 155 s isn't in the video any more: the next moment it has
        assertEquals(40_000L, PlayerTimes.videoAt(155_000, rec, clip, obs, studio, 80_000))
        assertEquals(160_000L, PlayerTimes.soundAt(40_000, rec, clip, obs, studio))
        assertEquals(165_000L, PlayerTimes.soundAt(45_000, rec, clip, obs, studio))
        // past the last moment it has: the end of it
        val short = listOf(VideoPart("v", 0, 20_000, 100_000))
        assertEquals(19_999L, PlayerTimes.videoAt(150_000, rec, clip, obs, short, 20_000))
    }

    @Test fun aVideoMadeBeforeTheCutOutLandsAfterIt() {
        val old = listOf(VideoPart("v", 0, 100_000, 100_000))
        assertEquals(130_000L, PlayerTimes.soundAt(25_000, rec, clip, obs, old))
    }

    @Test fun withoutPartsItCountsAlongWhatTheClipKeeps() {
        assertEquals(31_000L, PlayerTimes.videoAt(141_000, rec, clip, obs, null, 90_000))
        assertEquals(141_000L, PlayerTimes.soundAt(31_000, rec, clip, obs, null))
        // another recording's video: it can't be mapped through the recording, so the same
        assertEquals(31_000L, PlayerTimes.videoAt(141_000, rec, clip, "other.mkv", plain, 100_000))
        // and it is kept within the video
        assertEquals(20_000L, PlayerTimes.videoAt(141_000, rec, clip, obs, null, 20_000))
    }

    @Test fun previousAndNextGoThroughTheSessionInListOrder() {
        val a = Clip("a", 1_000, 2_000); val b = Clip("b", 5_000, 6_000); val c = Clip("c", 3_000, 4_000)
        val list = listOf(a, b, c)
        assertEquals(null to c, PlayerTimes.neighbours(list, "a"))
        assertEquals(a to b, PlayerTimes.neighbours(list, "c"))
        assertEquals(c to null, PlayerTimes.neighbours(list, "b"))
        val (p, n) = PlayerTimes.neighbours(list, "gone")
        assertNull(p); assertNull(n)
        assertEquals(null to null, PlayerTimes.neighbours(listOf(a), "a"))
    }

    @Test fun previousRestartsAfterThreeSeconds() {
        assertFalse(PlayerTimes.previousRestarts(0))
        assertFalse(PlayerTimes.previousRestarts(3_000))
        assertTrue(PlayerTimes.previousRestarts(3_001))
    }

    private fun sound(pos: Long, key: String = "k", playing: Boolean = true, paused: Boolean = false, ended: Boolean = false) =
        ClipPlayer.State(key, clip.startMs, clip.endMs, pos, playing, paused, ended = ended)

    @Test fun editAudioStartsWhereTheSoundIs() {
        assertEquals("playing", 150_000L, PlayerTimes.editMoment(clip, "k", sound(150_000)))
        assertEquals("paused", 150_000L, PlayerTimes.editMoment(clip, "k", sound(150_000, paused = true)))
        assertEquals("in a cut-out: where Play goes on", 130_000L, PlayerTimes.editMoment(clip, "k", sound(125_000, paused = true)))
    }

    @Test fun editAudioStartsAtTheClipsStartOtherwise() {
        assertNull("played to its end", PlayerTimes.editMoment(clip, "k", sound(200_000, paused = true, ended = true)))
        assertNull("at its end", PlayerTimes.editMoment(clip, "k", sound(200_000)))
        assertNull("stopped", PlayerTimes.editMoment(clip, "k", sound(150_000, playing = false)))
        assertNull("another clip", PlayerTimes.editMoment(clip, "k", sound(150_000, key = "other")))
    }

    @Test fun editAudiosMomentStaysInsideTheClip() {
        assertEquals(100_000L, PlayerTimes.editMoment(clip, "k", sound(90_000)))
        // the clip was made shorter than what is loaded
        assertEquals(200_000L, PlayerTimes.editMoment(clip, "k", sound(250_000).copy(toMs = 300_000)))
    }

    @Test fun editAudioFromTheVideoTakesTheSameMomentOfTheSound() {
        // 5 s into the part after the video's join: the recording's 135 s, past the sound's cut-out
        assertEquals(135_000L, PlayerTimes.editMomentInVideo(30_000, false, rec, clip, obs, plain))
        assertEquals("the video has cut-outs of its own", 165_000L, PlayerTimes.editMomentInVideo(45_000, false, rec, clip, obs, studio))
        assertEquals(PlayerTimes.soundAt(30_000, rec, clip, obs, plain), PlayerTimes.editMomentInVideo(30_000, false, rec, clip, obs, plain))
        assertNull("played to its end", PlayerTimes.editMomentInVideo(100_000, true, rec, clip, obs, plain))
    }
}
