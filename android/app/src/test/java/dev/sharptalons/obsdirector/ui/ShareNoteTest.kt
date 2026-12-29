package dev.sharptalons.obsdirector.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The words of the share sheet's note, and of the clip page's sound and files lines. */
class ShareNoteTest {
    @Test fun theNoteGoesOnlyWhenSwitchedOnAndNotEmpty() {
        assertEquals("Join us", ShareAsk.note(true, "  Join us \n"))
        assertNull(ShareAsk.note(true, "   "))
        assertNull(ShareAsk.note(false, "Join us"))
    }

    @Test fun theClipPageSaysWhoseSoundItUses() {
        fun page(words: String) = onClipPage(SwapLine(words, SwapAct.SYNC)).words
        assertEquals("Using the phone's sound", page("Phone's sound"))
        assertEquals("Using OBS's sound", page("OBS's sound"))
        assertEquals("Using OBS's and the phone's sound", page("OBS and phone sound"))
        assertEquals("Waiting for the PC", page("Waiting for the PC"))
        assertEquals("Get OBS's sound", clipPageKey(SwapAct.SYNC))
        assertEquals("Cancel", clipPageKey(SwapAct.CANCEL))
    }

    @Test fun theFilesInOneLine() {
        assertEquals("Sound 24 MB · Video 399 MB", filesLine(listOf(FileFacts("Sound · 24 MB", "a"), FileFacts("Video · 399 MB", "b"))))
    }
}
