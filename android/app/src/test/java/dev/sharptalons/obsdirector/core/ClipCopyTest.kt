package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ClipCopyTest {
    @get:Rule val tmp = TemporaryFolder()

    private val original = Clip("orig", 100_000, 400_000, note = "Sermon", tags = listOf("key"), createdAt = 1, name = "Sunday", number = 3,
        pc = "Old PC", favourite = true, suggested = true, recovered = true, skips = listOf(Skip(200_000, 210_000)))
    private val rec = Recording("s1", 0, session = true, clips = listOf(original), segments = listOf(AudioSeg("p", 0, 600_000)))

    private fun copy(start: Long = 150_000, end: Long = 280_000, skips: List<Skip> = emptyList(), c: Clip = original,
                     all: List<Recording> = listOf(rec), reserved: Pair<String, Int>? = null) =
        ClipCopy.of(all, rec.copy(clips = listOf(c)), c, start, end, skips, "new", 5_000, "PC", reserved)

    @Test fun theCopyTakesTheTimesNoteAndTagsAndIsOtherwiseNew() {
        val made = copy(skips = listOf(Skip(160_000, 170_000), Skip(500_000, 510_000)))
        assertEquals(Clip("new", 150_000, 280_000, note = "Sermon", tags = listOf("key"), createdAt = 5_000, name = "Sunday", number = 4,
            pc = "PC", skips = listOf(Skip(160_000, 170_000))), made)
        assertEquals(120_000, made.keptMs)
    }

    @Test fun theNumberIsTheNextOfThatName() {
        val other = Recording("s2", 0, clips = listOf(Clip("x", 0, 1000, name = "Sunday", number = 14), Clip("y", 0, 1000, name = "Monday", number = 40)))
        assertEquals(15, copy(all = listOf(rec, other)).number)
        assertEquals("a running clip keeps its number", 17, copy(all = listOf(rec, other), reserved = "Sunday" to 16).number)
        assertEquals(15, copy(all = listOf(rec, other), reserved = "Monday" to 41).number)
        assertEquals("a clip from before names counts in its own recording", 2, copy(c = original.copy(name = "", number = 0), all = listOf(rec, other)).number)
    }

    private fun files(dir: File, vararg names: String) = names.forEach { File(dir, it).writeText(it) }

    @Test fun whileTheSessionHasTheSoundNothingIsCopied() {
        val own = tmp.newFolder("own"); val obs = tmp.newFolder("obs")
        files(own, "o.m4a")
        val c = original.copy(ownFile = "o.m4a", ownFromMs = 90_000, ownToMs = 410_000)
        val made = ClipCopy.withSound(c, copy(c = c), true, own, obs, "stem")
        assertEquals("", made.ownFile)
        assertEquals(listOf("o.m4a"), own.list()!!.toList())
    }

    @Test fun whereTheSessionsSoundIsGoneTheCopyGetsItsOwnFile() {
        val own = tmp.newFolder("own"); val obs = tmp.newFolder("obs")
        files(own, "o.m4a")
        val c = original.copy(ownFile = "o.m4a", ownFromMs = 90_000, ownToMs = 410_000)
        val held = ArrayList<String>()
        val made = ClipCopy.withSound(c, copy(c = c), false, own, obs, "stem") { held += it }
        assertEquals("stem.m4a", made.ownFile)
        assertEquals(90_000L to 410_000L, made.ownFromMs to made.ownToMs)
        assertEquals(listOf("stem.m4a"), held)
        assertEquals("o.m4a", File(own, made.ownFile).readText())
    }

    @Test fun aMendedClipsCopyHasItsOwnMendedSound() {
        val own = tmp.newFolder("own"); val obs = tmp.newFolder("obs")
        files(obs, "r.m4a", "r.m4a.env")
        val c = original.copy(audioSource = "obs", sourceChosen = true, repairedFile = "r.m4a", repairedFromMs = 89_900, repairedToMs = 410_000, repairedAt = 7)
        val made = ClipCopy.withSound(c, copy(c = c), true, own, obs, "stem")
        assertEquals("obs" to "stem-obs.m4a", made.audioSource to made.repairedFile)
        assertTrue(made.sourceChosen)
        assertTrue(made.obsCovers(made.startMs, made.endMs))
        assertEquals("r.m4a.env", File(obs, "stem-obs.m4a.env").readText())
        // moved past what the mended sound holds: the live sound until it is made again
        val far = ClipCopy.withSound(c, copy(end = 500_000, c = c), true, own, obs, "far")
        assertEquals("live" to "", far.audioSource to far.repairedFile)
        // the file isn't there
        val gone = ClipCopy.withSound(c.copy(repairedFile = "none.m4a"), copy(c = c), true, own, obs, "gone")
        assertEquals("live" to "", gone.audioSource to gone.repairedFile)
    }

    /** What the sweeps do after a delete: every file no clip names goes. */
    private fun sweep(dir: File, used: List<String>) = dir.listFiles()!!.forEach { if (it.name.removeSuffix(".env") !in used) it.delete() }

    @Test fun deletingEitherClipLeavesTheOthersSound() {
        for (deleteOriginal in listOf(true, false)) {
            val own = tmp.newFolder(); val obs = tmp.newFolder()
            files(own, "o.m4a"); files(obs, "r.m4a", "r.m4a.env")
            val c = original.copy(ownFile = "o.m4a", audioSource = "obs", repairedFile = "r.m4a", repairedFromMs = 90_000, repairedToMs = 410_000)
            val made = ClipCopy.withSound(c, copy(c = c), false, own, obs, "stem")
            assertNotEquals(c.ownFile, made.ownFile); assertNotEquals(c.repairedFile, made.repairedFile)
            val left = if (deleteOriginal) made else c
            sweep(own, listOf(left.ownFile)); sweep(obs, listOf(left.repairedFile))
            assertTrue(File(own, left.ownFile).isFile)
            assertTrue(File(obs, left.repairedFile).isFile)
            assertTrue(File(obs, "${left.repairedFile}.env").isFile)
        }
    }

    @Test fun whetherTheSessionHoldsAPart() {
        val segs = listOf(AudioSeg("a", 0, 60_000), AudioSeg("b", 60_000, 120_000))
        assertTrue(ClipCopy.covered(segs, 10_000, 110_000) { true })
        assertTrue("a little short at the end", ClipCopy.covered(segs, 10_000, 120_800) { true })
        assertFalse(ClipCopy.covered(segs, 10_000, 130_000) { true })
        assertFalse(ClipCopy.covered(segs, 10_000, 110_000) { it != "b" })
        assertFalse(ClipCopy.covered(segs, 10_000, 110_000) { it != "a" })
        assertFalse(ClipCopy.covered(emptyList(), 10_000, 20_000) { true })
        assertFalse("half a second missing in the middle", ClipCopy.covered(listOf(AudioSeg("a", 0, 60_000), AudioSeg("b", 60_500, 120_000)), 10_000, 110_000) { true })
    }

    @Test fun aPartOfALongClipIsNotTheSameClip() {
        fun booth(id: String, from: Long, to: Long) = BoothClip(id, 1, from, to, emptyList(), "", emptyList(), "", "", "official", "", false, "")
        fun same(a: BoothClip, b: BoothClip) = Booth.overlaps(listOf(a, b))[a.id]!!.single().duplicate
        val long = booth("l", 0, 100_000)
        assertFalse(same(long, booth("s", 10_000, 30_000)))
        assertFalse(same(long, booth("s", 0, 49_000)))
        assertTrue(same(long, booth("s", 0, 50_000)))
        assertTrue(same(long, booth("s", 2_000, 101_000)))
        assertFalse("half of the longer but not 80% of the shorter", same(long, booth("s", 40_000, 120_000)))
    }
}

class ClipTitleTest {
    private val c = Clip("a", 0, 60_000, note = "Choir intro", name = "Sunday", number = 2)
    private val rec = Recording("s1", 0, clips = listOf(c))

    @Test fun aClipsOwnNameIsShownEverywhereItsNameIs() {
        val t = c.copy(title = "  For the newsletter ")
        assertEquals("For the newsletter", t.shortName())
        assertEquals("For the newsletter", t.fullName())
        assertEquals("For the newsletter", t.label)
        assertEquals("Clip 2 – Choir intro", c.shortName())
        assertEquals("Choir intro", c.label)
        assertEquals("For the newsletter", t.copy(number = 0, name = "").shortName())
    }

    @Test fun theSuggestedNameIsTheClipsOwnWithCopy() {
        assertEquals("Choir intro copy", ClipCopy.suggestName(listOf(rec), c))
        val one = rec.copy(clips = listOf(c, c.copy(id = "b", title = "Choir intro copy")))
        assertEquals("Choir intro copy 2", ClipCopy.suggestName(listOf(one), c))
        assertEquals("a copy of a copy counts on", "Choir intro copy 2", ClipCopy.suggestName(listOf(one), one.clips[1]))
        assertEquals("Clip 2 copy", ClipCopy.suggestName(listOf(rec), c.copy(note = "")))
        assertEquals("Clip copy", ClipCopy.suggestName(listOf(rec), c.copy(note = "", number = 0)))
        assertTrue(ClipCopy.suggestName(listOf(rec), c.copy(note = "x".repeat(300))).length <= ClipCopy.NAME_MAX)
    }

    @Test fun theCopyCarriesTheNameGiven() {
        val made = ClipCopy.of(listOf(rec), rec, c, 0, 30_000, emptyList(), "n", 5, "PC", title = "  Short one ")
        assertEquals("Short one", made.title)
        assertEquals(3, made.number)
        val back = kotlinx.serialization.json.Json.decodeFromString(Clip.serializer(), kotlinx.serialization.json.Json.encodeToString(Clip.serializer(), made))
        assertEquals("Short one", back.title)
        assertTrue(Exports.clipFileName(rec, made), Exports.clipFileName(rec, made).endsWith(" – Clip 3 – Short one"))
    }
}
