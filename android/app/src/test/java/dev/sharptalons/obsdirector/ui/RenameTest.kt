package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.CaptionLine
import dev.sharptalons.obsdirector.core.CaptionWord
import dev.sharptalons.obsdirector.core.Clip
import org.junit.Assert.assertEquals
import org.junit.Test

/** Rename writes the name where the clip keeps it, and the players' words hold through a pause. */
class RenameTest {
    @Test fun `a clip's own name, else its note`() {
        val noted = Clip("c", 0, 10_000, note = "Choir", number = 2)
        assertEquals("Choir intro", renamed(noted, " Choir intro ").note)
        assertEquals("", renamed(noted, "Choir intro").title)
        val copy = noted.copy(title = "Short one")
        assertEquals("Shorter", renamed(copy, "Shorter").title)
        assertEquals("Choir", renamed(copy, "Shorter").note)
    }

    @Test fun `the line said stays up until the next one`() {
        fun line(id: String, from: Long) = CaptionLine(id, from, from + 1000, listOf(CaptionWord(id, from, from + 1000)))
        val lines = listOf(line("a", 1000), line("b", 5000))
        assertEquals(-1, lineSaid(lines, 500))
        assertEquals(0, lineSaid(lines, 1500))
        assertEquals(0, lineSaid(lines, 3000))
        assertEquals(1, lineSaid(lines, 5500))
    }
}
