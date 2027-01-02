package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

/** What every file made of a clip is called: "recording – Clip N – note". */
class FileNamesTest {
    private val clip = Clip("c", 60_000, 90_000, note = "Choir intro", number = 2, name = "2027-01-03 10-00-00")
    private val recorded = Recording("session-1", 1_798_970_000_000, session = true, obs = listOf(ObsSpan("2027-01-03 10-00-00.mkv", 0, 600_000, 0)), clips = listOf(clip))

    @Test fun `the OBS recording, the number and the note`() {
        assertEquals("2027-01-03 10-00-00 – Clip 2 – Choir intro", Exports.clipFileName(recorded, clip))
        assertEquals("2027-01-03 10-00-00 – Clip 2", Exports.clipFileName(recorded, clip.copy(note = "")))
        assertEquals("2027-01-03 10-00-00 – Clip 2 – Sunday choir", Exports.clipFileName(recorded, clip.copy(title = " Sunday choir ")))
        assertEquals("2027-01-03 10-00-00 – Clip at 00-01-00 – Choir intro", Exports.clipFileName(recorded, clip.copy(number = 0)))
    }

    @Test fun `where OBS didn't record, when the session began in the same form`() {
        val r = recorded.copy(obs = emptyList())
        val stamp = SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.US).format(java.util.Date(r.startedAt))
        assertEquals("$stamp – Clip 2 – Choir intro", Exports.clipFileName(r, clip))
    }

    @Test fun `a project's file has its name in front`() {
        assertEquals("Project 1 – 2027-01-03 10-00-00 – Clip 2 – Choir intro", Exports.projectFileName("Project 1", recorded, clip))
    }

    @Test fun `only characters a file can have`() {
        val name = Exports.clipFileName(recorded, clip.copy(note = "a/b\\c:d*e?f\"g<h>i|j\nk."))
        assertEquals("2027-01-03 10-00-00 – Clip 2 – a_b_c_d_e_f_g_h_i_j_k", name)
    }

    @Test fun `never over 120 letters or 200 bytes, and no letter cut in half`() {
        assertEquals(120, Exports.clipFileName(recorded, clip.copy(note = "x".repeat(300))).length)
        for (note in listOf("歌".repeat(140), "😀".repeat(100))) {
            val name = Exports.projectFileName("Project 1", recorded, clip.copy(note = note))
            assertTrue(name.toByteArray().size <= 200)
            assertFalse(Character.isHighSurrogate(name.last()))
        }
    }
}
