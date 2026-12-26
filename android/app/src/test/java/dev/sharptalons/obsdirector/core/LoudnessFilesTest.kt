package dev.sharptalons.obsdirector.core

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LoudnessFilesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val values = List(1000) { (it % 97) / 96f }
    private val rec = Recording("session-1", 0, session = true, envelope = values)
    private val json = Json { encodeDefaults = true }
    private fun dir() = File(tmp.root, "loudness")
    private fun same(a: List<Float>, b: List<Float>) = assertArrayEquals(a.toFloatArray(), b.toFloatArray(), 1f / 65535)

    @Test fun roundTrip() {
        val kept = LoudnessFiles(dir()).write(listOf(rec)).single()
        assertTrue("the list goes without the values", kept.envelope.isEmpty())
        assertFalse(json.encodeToString(kept).contains("0.5"))
        same(values, LoudnessFiles(dir()).read(listOf(kept)).single().envelope)
        assertEquals(listOf("session-1.bin"), dir().list()!!.toList())
    }

    @Test fun onlyAChangedOneIsWrittenAgain() {
        val store = LoudnessFiles(dir())
        store.write(listOf(rec))
        val f = File(dir(), "session-1.bin"); f.delete()
        store.write(listOf(rec.copy(durationMs = 5)))
        assertFalse(f.exists())
        store.write(listOf(rec.copy(envelope = values + 1f)))
        assertEquals(5L + 2 * 1001, f.length())
        // read back, then saved as it is: not written
        val read = store.read(listOf(rec.copy(envelope = emptyList())))
        f.delete(); store.write(read)
        assertFalse(f.exists())
    }

    @Test fun anOldListIsTakenOverAndItsValuesAreNewerThanAFile() {
        val store = LoudnessFiles(dir())
        // a takeover stopped midway: a file is there, the list still has the values
        store.write(listOf(rec.copy(envelope = listOf(1f))))
        val again = LoudnessFiles(dir())
        val old = again.read(listOf(rec)).single()
        assertSame(rec, old)
        assertTrue(again.write(listOf(old)).single().envelope.isEmpty())
        same(values, LoudnessFiles(dir()).read(listOf(rec.copy(envelope = emptyList()))).single().envelope)
    }

    @Test fun whenTheFileCantBeWrittenTheListKeepsTheValues() {
        tmp.newFile("loudness") // a file where the folder should be
        val kept = LoudnessFiles(dir()).write(listOf(rec)).single()
        assertEquals(values, kept.envelope)
    }

    @Test fun goneEntriesAreSweptAndNamesNeverShareAFile() {
        val store = LoudnessFiles(dir())
        val a = Recording("a b.mkv", 0, envelope = listOf(0.25f)); val b = Recording("a_b.mkv", 0, envelope = listOf(0.75f))
        store.write(listOf(rec, a, b))
        assertEquals(3, dir().list()!!.size)
        store.sweep(listOf(a, b))
        assertEquals(2, dir().list()!!.size)
        // put back (an Undo): written again
        store.write(listOf(rec, a, b))
        same(values, LoudnessFiles(dir()).read(listOf(rec.copy(envelope = emptyList()))).single().envelope)
    }
}
