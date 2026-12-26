package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class FolderMoveTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var main: File
    private lateinit var movies: File
    private lateinit var music: File
    private lateinit var downloads: File
    private lateinit var journal: File
    /** the videos' saved addresses, as the app keeps them */
    private var saved = mutableMapOf<String, String>()

    /** stands for a die: nothing in the mover catches it */
    private class Died : Error()

    @Before fun folders() {
        val root = tmp.newFolder("storage")
        main = File(root, "OBS Director")
        movies = File(root, "Movies/OBS Director")
        music = File(root, "Music/OBS Director")
        downloads = File(root, "Download/OBS Director")
        journal = File(tmp.newFolder("app"), "folder-move")
    }

    private fun file(dir: File, path: String, words: String = path) = File(dir, path).apply { parentFile!!.mkdirs(); writeText(words) }

    private fun tree(dir: File = main): Map<String, String> =
        dir.walkTopDown().filter { it.isFile }.associate { it.relativeTo(dir).path to it.readText() }

    private fun refs(vararg at: Pair<String, File>): Map<String, List<String>> {
        saved = at.associate { it.first to PlainFiles.addressOf(it.second) }.toMutableMap()
        return at.associate { it.second.canonicalPath to listOf(PlainFiles.addressOf(it.second)) }
    }

    private fun keep(from: List<String>, to: File): Boolean {
        saved.replaceAll { _, address -> if (address in from) PlainFiles.addressOf(to) else address }
        return true
    }

    private fun mover(savedAt: Map<String, List<String>> = emptyMap(), ops: FileOps = FileOps(),
                      store: (List<String>, File) -> Boolean = ::keep) =
        FolderMover(main, listOf(movies, music, downloads), journal, savedAt, store, ops = ops)

    private val noRename = object : FileOps() {
        // a rename within one folder (the copy taking its name) still works
        override fun rename(from: File, to: File) = from.parentFile == to.parentFile && from.renameTo(to)
    }

    @Test fun aMoveIsToldFromTheOldFileWhetherRenamedOrCopied() {
        for (ops in listOf(FileOps(), noRename)) {
            val old = file(movies, "Videos/a.mp4")
            val told = ArrayList<Pair<File, File>>()
            FolderMover(main, listOf(movies), journal, emptyMap(), ::keep, ops = ops, onMoved = { from, to -> told += from to to }).run()
            assertEquals(1, told.size)
            assertEquals(old, told[0].first)
            assertEquals("Videos/a.mp4", told[0].second.readText())
        }
    }

    @Test fun everythingMovesKeepingItsSubfolderAndTheOldFoldersGo() {
        file(movies, "Videos/a.mp4"); file(movies, "Clip Studio/b.mp4"); file(music, "Clips/c.m4a")
        file(music, "Sessions/d.m4a"); file(downloads, "Clip lists/e.edl"); file(downloads, "Logs/f.txt")
        file(downloads, "Mine/deeper/g.bin")
        val r = mover().run()
        assertEquals(7, r.moved)
        assertEquals(0, r.failed)
        assertEquals(setOf("Videos/a.mp4", "Clip Studio/b.mp4", "Clips/c.m4a", "Sessions/d.m4a", "Clip lists/e.edl", "Logs/f.txt", "Mine/deeper/g.bin"), tree().keys)
        assertEquals("Videos/a.mp4", tree()["Videos/a.mp4"])
        // the three folders are gone, the ones above them stay
        for (old in listOf(movies, music, downloads)) { assertFalse(old.exists()); assertTrue(old.parentFile!!.exists()) }
        // both the old and the new paths are looked at again
        assertEquals(14, r.touched.size)
        assertFalse(journal.exists())
    }

    @Test fun looseFilesGoByTheirType() {
        for (n in listOf("s.m4a", "v.mp4", "l.edl", "l.csv", "l.xml", "l.fcpxml", "l.txt", "OBS-Director-log-1.txt", "other.zip")) file(downloads, n)
        mover().run()
        assertEquals(setOf("Clips/s.m4a", "Videos/v.mp4", "Clip lists/l.edl", "Clip lists/l.csv", "Clip lists/l.xml", "Clip lists/l.fcpxml",
            "Clip lists/l.txt", "Logs/OBS-Director-log-1.txt", "other.zip"), tree().keys)
    }

    @Test fun aTakenNameGetsANumberAndNothingIsOverwritten() {
        file(main, "Videos/a.mp4", "already there")
        file(movies, "Videos/a.mp4", "from movies"); file(downloads, "Videos/a.mp4", "from download")
        mover().run()
        assertEquals(mapOf("Videos/a.mp4" to "already there", "Videos/a (2).mp4" to "from movies", "Videos/a (3).mp4" to "from download"), tree())
    }

    @Test fun androidsOwnFilesStayAndSoDoesAFolderThatIsNotEmpty() {
        file(movies, "Videos/.pending-123-a.mp4"); file(movies, "Videos/.trashed-123-b.mp4"); file(music, ".nomedia"); file(movies, "Videos/c.mp4")
        File(downloads, "empty/inside").mkdirs()
        val outside = file(movies.parentFile!!, "holiday.mp4")
        val r = mover().run()
        assertEquals(1, r.moved)
        assertEquals(setOf("Videos/.pending-123-a.mp4", "Videos/.trashed-123-b.mp4"), tree(movies).keys)
        assertTrue(File(music, ".nomedia").exists())
        assertFalse(downloads.exists())
        assertTrue(outside.exists())
    }

    @Test fun savedAddressesFollowTheirFiles() {
        val a = file(movies, "Videos/a.mp4"); val b = file(movies, "Videos/b.mp4")
        file(main, "Videos/a.mp4", "someone else's")
        val elsewhere = file(tmp.root, "chosen/c.mp4")
        val at = refs("one" to a, "two" to b, "three" to elsewhere)
        mover(at).run()
        assertEquals(PlainFiles.addressOf(File(main, "Videos/a (2).mp4")), saved["one"])
        assertEquals(PlainFiles.addressOf(File(main, "Videos/b.mp4")), saved["two"])
        assertEquals(PlainFiles.addressOf(elsewhere), saved["three"])
    }

    @Test fun anAddressStaysWithAFileThatDidNotMove() {
        val a = file(movies, "Videos/a.mp4")
        val at = refs("one" to a)
        val stuck = object : FileOps() {
            override fun rename(from: File, to: File) = false
            override fun copy(from: File, to: File) = throw IOException("no")
        }
        val r = mover(at, stuck).run()
        assertEquals(1, r.failed)
        assertEquals(PlainFiles.addressOf(a), saved["one"])
        assertTrue(a.exists())
    }

    @Test fun aRenameThatFailsIsCopiedInstead() {
        val a = file(movies, "Videos/a.mp4", "all of it")
        a.setLastModified(1_700_000_000_000)
        val at = refs("one" to a)
        val r = mover(at, noRename).run()
        assertEquals(1, r.moved)
        assertEquals(mapOf("Videos/a.mp4" to "all of it"), tree())
        assertEquals(1_700_000_000_000, File(main, "Videos/a.mp4").lastModified())
        assertFalse(a.exists())
        assertEquals(PlainFiles.addressOf(File(main, "Videos/a.mp4")), saved["one"])
    }

    @Test fun aCopyThatFailsHalfWayLeavesTheFileAndGoesOn() {
        file(movies, "Videos/a.mp4", "first file"); file(movies, "Videos/b.mp4", "second file")
        val ops = object : FileOps() {
            override fun rename(from: File, to: File) = from.parentFile == to.parentFile && from.renameTo(to)
            override fun copy(from: File, to: File) {
                if (from.name == "a.mp4") { to.writeText("fir"); throw IOException("no space") }
                super.copy(from, to)
            }
        }
        val r = mover(ops = ops).run()
        assertEquals(1, r.failed)
        assertEquals(1, r.moved)
        assertEquals("first file", File(movies, "Videos/a.mp4").readText())
        assertEquals(mapOf("Videos/b.mp4" to "second file"), tree())
        // and the next start tries it again
        assertEquals(1, mover().run().moved)
        assertEquals("first file", tree()["Videos/a.mp4"])
    }

    @Test fun aShortCopyNeverCostsTheOriginal() {
        val a = file(movies, "Videos/a.mp4", "all of it")
        val short = object : FileOps() {
            override fun rename(from: File, to: File) = from.parentFile == to.parentFile && from.renameTo(to)
            override fun copy(from: File, to: File) = to.writeText("all")
        }
        assertEquals(1, mover(ops = short).run().failed)
        assertEquals("all of it", a.readText())
        assertEquals(emptyMap<String, String>(), tree())
    }

    @Test fun anOriginalThatCannotBeRemovedIsNotDoubled() {
        val a = file(movies, "Videos/a.mp4")
        val ops = object : FileOps() {
            override fun rename(from: File, to: File) = from.parentFile == to.parentFile && from.renameTo(to)
            override fun delete(file: File) = false
        }
        repeat(3) { assertEquals(1, mover(ops = ops).run().failed) }
        assertTrue(a.exists())
        assertEquals(emptyMap<String, String>(), tree())
    }

    @Test fun runningTwiceDoesNothingMore() {
        file(movies, "Videos/a.mp4")
        assertEquals(1, mover().run().moved)
        val after = tree()
        val again = mover().run()
        assertEquals(0, again.moved)
        assertEquals(0, again.failed)
        assertEquals(after, tree())
    }

    @Test fun dyingBetweenTheMoveAndTheStoreIsMended() {
        val a = file(movies, "Videos/a.mp4")
        val at = refs("one" to a)
        try { mover(at) { _, _ -> throw Died() }.run(); fail() } catch (_: Died) { }
        assertFalse(a.exists())
        assertEquals(PlainFiles.addressOf(a), saved["one"])
        // the next start can't tell from the address any more: the journal can
        val r = mover().run()
        assertEquals(1, r.moved)
        assertEquals(PlainFiles.addressOf(File(main, "Videos/a.mp4")), saved["one"])
        assertFalse(journal.exists())
    }

    @Test fun anAddressThatCannotBeWrittenDownStopsTheRunAndIsKeptForNextTime() {
        val a = file(movies, "Videos/a.mp4"); val b = file(movies, "Videos/b.mp4")
        val at = refs("one" to a, "two" to b)
        assertEquals(1, mover(at) { _, _ -> false }.run().moved)
        assertEquals(1, listOf(a, b).count { it.exists() })
        mover(at).run()
        assertEquals(setOf(PlainFiles.addressOf(File(main, "Videos/a.mp4")), PlainFiles.addressOf(File(main, "Videos/b.mp4"))), saved.values.toSet())
    }

    @Test fun dyingBetweenTheCopyAndTheDeleteLeavesOneFile() {
        val a = file(movies, "Videos/a.mp4", "all of it")
        val at = refs("one" to a)
        val dies = object : FileOps() {
            override fun rename(from: File, to: File) = from.parentFile == to.parentFile && from.renameTo(to)
            override fun delete(file: File): Boolean = throw Died()
        }
        try { mover(at, dies).run(); fail() } catch (_: Died) { }
        assertTrue(a.exists())
        mover(at).run()
        assertFalse(a.exists())
        assertEquals(mapOf("Videos/a.mp4" to "all of it"), tree())
        assertEquals(PlainFiles.addressOf(File(main, "Videos/a.mp4")), saved["one"])
    }

    @Test fun aHalfCopyLeftByADieIsSweptAway() {
        val a = file(movies, "Videos/a.mp4", "all of it")
        file(main, "Videos/.obsd-12345.part", "all")
        mover().run()
        assertEquals(mapOf("Videos/a.mp4" to "all of it"), tree())
        assertFalse(a.exists())
    }

    @Test fun itStopsWhenTheFolderIsNoLongerWanted() {
        file(movies, "Videos/a.mp4")
        val r = FolderMover(main, listOf(movies), journal, emptyMap(), ::keep, goOn = { false }).run()
        assertEquals(0, r.moved)
        assertTrue(File(movies, "Videos/a.mp4").exists())
    }
}
