package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class PlainFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun source(words: String = "new") = tmp.newFile().apply { writeText(words) }
    private fun names(dir: File) = dir.list().orEmpty().sorted()

    @Test fun whereAFileGoes() {
        // with access, without, and with a folder of the person's own; a failure falls to the next
        assertEquals(listOf(Place.MAIN, Place.DOWNLOAD), savePlaces(chosen = false, access = true))
        assertEquals(listOf(Place.DOWNLOAD), savePlaces(chosen = false, access = false))
        assertEquals(listOf(Place.CHOSEN, Place.MAIN, Place.DOWNLOAD), savePlaces(chosen = true, access = true))
        assertEquals(listOf(Place.CHOSEN, Place.DOWNLOAD), savePlaces(chosen = true, access = false))
    }

    @Test fun whichSubfolderEachKindGoesIn() {
        assertEquals("Videos", ShareOut.subFor("video/mp4", "a.mp4", "videos"))
        assertEquals("Clips", ShareOut.subFor("audio/mp4", "a.m4a", "exports"))
        assertEquals("Sessions", ShareOut.subFor("audio/mp4", "2026-12-20 10-00-00.m4a", "aac"))
        assertEquals("Clip lists", ShareOut.subFor("text/plain", "list.txt", "exports"))
        assertEquals("Clip lists", ShareOut.subFor("application/octet-stream", "list.edl"))
        assertEquals("Logs", ShareOut.subFor("text/plain", "OBS-Director-log-20261226.txt", "exports"))
    }

    @Test fun writingNeverOverwrites() {
        val dir = File(tmp.root, "OBS Director/Clips")
        val first = PlainFiles.write(source("one"), dir, "a.m4a")
        val second = PlainFiles.write(source("two"), dir, "a.m4a")
        val third = PlainFiles.write(source("three"), dir, "a.m4a")
        assertEquals(listOf("a (2).m4a", "a (3).m4a", "a.m4a"), names(dir))
        assertEquals(listOf("one", "two", "three"), listOf(first, second, third).map { it.readText() })
    }

    @Test fun aWriteThatFailsLeavesNothingThatLooksFinished() {
        val dir = File(tmp.root, "Videos")
        val halfway = object : FileOps() {
            override fun copy(from: File, to: File) { to.writeText("ha"); throw IOException("no space") }
        }
        try { PlainFiles.write(source("whole"), dir, "a.mp4", halfway); fail() } catch (_: IOException) { }
        assertEquals(emptyList<String>(), names(dir))
        val short = object : FileOps() { override fun copy(from: File, to: File) = to.writeText("wh") }
        try { PlainFiles.write(source("whole"), dir, "a.mp4", short); fail() } catch (_: IllegalStateException) { }
        val noRename = object : FileOps() { override fun rename(from: File, to: File) = false }
        try { PlainFiles.write(source("whole"), dir, "a.mp4", noRename); fail() } catch (_: IllegalStateException) { }
        assertEquals(emptyList<String>(), names(dir))
    }

    @Test fun whileItIsWrittenTheFileHasAHiddenName() {
        val dir = File(tmp.root, "Videos")
        var seen = emptyList<String>()
        PlainFiles.write(source(), dir, "a.mp4", object : FileOps() {
            override fun copy(from: File, to: File) { super.copy(from, to); seen = names(dir) }
        })
        assertEquals(1, seen.size)
        assertTrue(seen[0].startsWith(".") && seen[0].endsWith(".part"))
        assertEquals(listOf("a.mp4"), names(dir))
    }

    @Test fun namesTheStorageRefuses() {
        assertEquals("a_b_c_.mp4", PlainFiles.safeName("a:b?c*.mp4"))
        val long = PlainFiles.safeName("ä".repeat(200) + ".m4a")
        assertTrue(long.toByteArray().size <= 240 && long.endsWith(".m4a"))
    }

    @Test fun fileAddressesGoThereAndBack() {
        val f = File(tmp.root, "OBS Director/Videos/Choir – intro #2 100%.mp4")
        val address = PlainFiles.addressOf(f)
        assertTrue(address.startsWith("file:"))
        assertEquals(f, PlainFiles.fileOf(address))
        assertNull(PlainFiles.fileOf("content://media/external_primary/downloads/4"))
        assertNull(PlainFiles.fileOf(""))
    }

    @Test fun deletingAndRenamingOnFiles() {
        val dir = tmp.newFolder("Videos")
        val a = File(dir, "a.mp4").apply { writeText("a") }
        val b = File(dir, "b.mp4").apply { writeText("b") }
        // a taken name is never taken over
        val renamed = PlainFiles.rename(a, "b.mp4")
        assertEquals("b (2).mp4", renamed.name)
        assertEquals("b", b.readText())
        assertTrue(PlainFiles.delete(renamed))
        assertTrue(PlainFiles.delete(renamed)) // already gone
        assertEquals(listOf("b.mp4"), names(dir))
        // a folder is never deleted
        assertFalse(PlainFiles.delete(dir))
    }

    private fun replace(dir: File, old: String, src: File, name: String) = PlainFiles.replace(old, name,
        save = { runCatching { PlainFiles.write(src, dir, it) }.getOrNull() },
        delete = { PlainFiles.fileOf(it)?.let(PlainFiles::delete) },
        rename = { f, to -> PlainFiles.rename(f, to) })

    @Test fun replacingLeavesOneFileUnderItsName() {
        val dir = tmp.newFolder("Videos")
        val old = PlainFiles.write(source("old"), dir, "a.mp4")
        val new = replace(dir, PlainFiles.addressOf(old), source("new"), "a.mp4")!!
        assertEquals(listOf("a.mp4"), names(dir))
        assertEquals("new", new.readText())
        // a new one that can't be saved leaves the old one as it was
        assertNull(replace(dir, PlainFiles.addressOf(new), File(tmp.root, "missing"), "a.mp4"))
        assertEquals("new", new.readText())
        assertEquals(listOf("a.mp4"), names(dir))
    }
}
