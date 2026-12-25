package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sizes a video can come to the phone in, for what the video really is. */
class VideoSizesTest {
    private val minute = 100_000L
    private fun offered(w: Int, h: Int, bytes: Long = 0) = VideoSizes.choices(VideoInfo(w, h, 30.0, bytes), minute)
    private fun titles(w: Int, h: Int) = offered(w, h).map { it.title }
    private fun suggested(w: Int, h: Int) = offered(w, h).single { it.suggested }.quality

    @Test fun eachSizeOfVideoOffersItsOwnAndSmallerOnes() {
        assertEquals(listOf("Original · 2160p", "1440p", "1080p", "720p"), titles(3840, 2160))
        assertEquals(listOf("Original · 1080p", "720p", "480p", "360p"), titles(1920, 1080))
        assertEquals(listOf("Original · 720p", "480p", "360p"), titles(1280, 720))
        assertEquals(listOf("Original · 480p", "360p"), titles(854, 480))
        assertEquals(listOf("Original · 360p"), titles(640, 360))
        assertEquals("portrait is named by its shorter side", listOf("Original · 1080p", "720p", "480p", "360p"), titles(1080, 1920))
        assertEquals("an odd height takes the nearest name, the pixels say the rest", "Original · 1080p", titles(1920, 1036).first())
        assertEquals("1920 × 1036, 30 frames a second", offered(1920, 1036).first().line)
        assertEquals("1920 × 1080, 29.97 frames a second", VideoSizes.choices(VideoInfo(1920, 1080, 30000.0 / 1001), minute).first().line)
    }

    @Test fun sevenTwentyIsSuggestedOnlyWhenTheVideoIsLarger() {
        assertEquals("720", suggested(3840, 2160)); assertEquals("720", suggested(1920, 1080)); assertEquals("720", suggested(1080, 1920))
        assertEquals("full", suggested(1280, 720)); assertEquals("full", suggested(854, 480)); assertEquals("full", suggested(640, 360))
        assertEquals("Good for WhatsApp, Status and Reels", offered(1920, 1080)[1].line)
        assertEquals("Smaller and quicker to send", offered(1920, 1080)[2].line)
    }

    @Test fun theSuggestedSizeThatDoesNotFitGivesTheLargestThatDoes() {
        val c = offered(1920, 1080)
        assertEquals("720", VideoSizes.first(c) { true })
        val room = c.single { it.quality == "480" }.bytes
        assertEquals("480", VideoSizes.first(c) { it.bytes <= room })
        assertEquals("nothing fits: the suggested one, which says why", "720", VideoSizes.first(c) { false })
    }

    @Test fun aCopyIsNeverSaidToBeLargerAndIsLeftOutWhenItSavesLittle() {
        // a finished original smaller than the usual 720p copy: its true size, and no copy that wouldn't help
        val small = offered(1920, 1080, bytes = 10_000_000)
        assertEquals(10_000_000L, small.first().bytes); assertTrue(small.first().exact)
        assertEquals(listOf("full", "360"), small.map { it.quality })
        assertEquals("full", small.single { it.suggested }.quality)
        assertTrue(small.all { it.bytes <= 10_000_000 })
        assertEquals("730 lines: 720p would save next to nothing", listOf("full", "480", "360"), offered(1298, 730, bytes = 19_500_000).map { it.quality })
    }

    @Test fun anUnknownVideoPromisesNothingAboveSevenTwenty() {
        val c = VideoSizes.choices(null, minute)
        assertEquals(listOf("full" to "Original", "720" to "720p"), c.map { it.quality to it.title })
        assertEquals("The PC hasn't told its size yet", c.first().line)
        assertEquals("720", c.single { it.suggested }.quality)
    }

    /** A still picture that fills a gap has its video's own frame, whatever size was downloaded. */
    @Test fun aStillPictureTakesTheVideosShapeAndSize() {
        assertEquals(Triple(854, 480, 1_000_000), VideoSizes.still(854, 480))
        assertEquals(Triple(640, 360, 700_000), VideoSizes.still(640, 360))
        assertEquals(Triple(480, 854, 1_000_000), VideoSizes.still(480, 854))
        assertEquals(Triple(1280, 720, 1_500_000), VideoSizes.still(1280, 720))
        assertEquals(Triple(1920, 1036, 1_500_000), VideoSizes.still(1921, 1037))
    }

    @Test fun aSizeAtOrAboveTheVideosOwnIsTheOriginal() {
        val v = VideoInfo(854, 480)
        assertEquals("full", VideoSizes.effective("720", v)); assertEquals("full", VideoSizes.effective("480", v))
        assertEquals("360", VideoSizes.effective("360", v)); assertEquals("720", VideoSizes.effective("720", null))
        // the size becomes known while the sheet is open: a choice still offered stays, one that is gone is the original
        assertEquals("720", VideoSizes.keep("720", offered(1920, 1080)))
        assertEquals("full", VideoSizes.keep("720", offered(854, 480)))
        assertTrue(VideoSizes.rank("full") > VideoSizes.rank("1440") && VideoSizes.rank("1440") > VideoSizes.rank("360"))
    }
}
