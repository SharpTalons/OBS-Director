package dev.sharptalons.obsdirector.audio

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ClipPlaylistTest {
    private val f0 = File("a"); private val f1 = File("b"); private val f2 = File("c")
    // the session audio, a minute a file
    private val pieces = listOf(f0 to 0L, f1 to 60_000L, f2 to 120_000L)

    @Test fun onePlaylistWithTheCutOutsLeftOut() {
        val list = ClipPlaylist.playlist(pieces, 30_000, 150_000, listOf(70_000L to 80_000L))
        assertEquals(listOf(
            ClipPlaylist.Item(f0, 30_000, 60_000, 30_000),
            ClipPlaylist.Item(f1, 0, 10_000, 60_000),
            ClipPlaylist.Item(f1, 20_000, 60_000, 80_000),
            ClipPlaylist.Item(f2, 0, 30_000, 120_000)), list)
    }

    @Test fun aSeekOnlyFindsItsPlace() {
        val list = ClipPlaylist.playlist(pieces, 30_000, 150_000, listOf(70_000L to 80_000L))
        assertEquals(0 to 0L, ClipPlaylist.place(list, 30_000))
        assertEquals(2 to 5_000L, ClipPlaylist.place(list, 85_000))
        assertEquals(3 to 30_000L, ClipPlaylist.place(list, 150_000))
        assertEquals(3 to 30_000L, ClipPlaylist.place(list, 999_000))   // held within the last item
        assertEquals(0 to 0L, ClipPlaylist.place(list, 0))
    }

    @Test fun cutOutsAreJumped() {
        val skips = listOf(70_000L to 80_000L, 75_000L to 90_000L)
        assertEquals(90_000L, ClipPlaylist.pastSkips(70_000, skips))
        assertEquals(90_000L, ClipPlaylist.pastSkips(76_000, skips))
        assertEquals(69_999L, ClipPlaylist.pastSkips(69_999, skips))
        assertEquals(90_000L, ClipPlaylist.pastSkips(90_000, skips))
    }

    @Test fun anAacFileOfUnknownLengthPlaysToItsEnd() {
        val list = ClipPlaylist.playlist(listOf(f0 to 0L), 0, Long.MAX_VALUE / 4, emptyList())
        assertEquals(listOf(ClipPlaylist.Item(f0, 0, C.TIME_END_OF_SOURCE, 0)), list)
        assertEquals(0 to 4_000_000L, ClipPlaylist.place(list, 4_000_000))
    }

    @Test fun nothingToPlay() {
        assertTrue(ClipPlaylist.playlist(pieces, 30_000, 30_000, emptyList()).isEmpty())
        assertTrue(ClipPlaylist.playlist(pieces, 30_000, 60_000, listOf(0L to 100_000L)).isEmpty())
        assertTrue(ClipPlaylist.playlist(emptyList(), 0, 60_000, emptyList()).isEmpty())
        // a stretch starting before the first file: from where the audio starts
        assertEquals(ClipPlaylist.Item(f1, 0, 5_000, 60_000), ClipPlaylist.playlist(listOf(f1 to 60_000L), 50_000, 65_000, emptyList()).single())
    }
}
