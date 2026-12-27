package dev.sharptalons.obsdirector.ui

import android.content.SharedPreferences
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.SavedClips
import dev.sharptalons.obsdirector.core.SavedFiles
import dev.sharptalons.obsdirector.core.Skip
import dev.sharptalons.obsdirector.core.VideoInfo
import dev.sharptalons.obsdirector.core.VideoJob
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Clip info's size and place of a clip's files. */
class ClipFileFactsTest {
    /** minute-long pieces of 600 000 bytes: 10 000 bytes a second */
    private fun piece(minute: Int, bytes: Long = 600_000) = Piece(bytes, minute * 60_000L, (minute + 1) * 60_000L)
    private fun clip(a: Long, b: Long, vararg cut: Skip) = Clip("c", a, b, createdAt = 0, skips = cut.toList())

    @Test fun aClipTakesItsShareOfEachPieceNotTheWholeSession() {
        val pieces = (0..9).map { piece(it) }
        assertEquals(300_000L, stretchBytes(pieces.take(1), clip(10_000, 40_000).keptParts()))
        // 50 s of the first, all of the second, 5 s of the third
        assertEquals(1_150_000L, stretchBytes(pieces, clip(10_000, 125_000).keptParts()))
        // the pieces' own sizes count
        assertEquals(100_000L + 50_000L, stretchBytes(listOf(piece(0), piece(1, 300_000)), clip(50_000, 70_000).keptParts()))
    }

    @Test fun cutOutsAreLeftOutAcrossPieces() {
        val c = clip(10_000, 125_000, Skip(30_000, 90_000), Skip(121_000, 123_000))
        // 115 s less 60 and 2 cut out: 53 s
        assertEquals(530_000L, stretchBytes((0..2).map { piece(it) }, c.keptParts()))
    }

    @Test fun oneFileOfRepairedSoundIsSharedByTheSameRule() {
        // 4 minutes of repaired sound from 1:00, a one-minute clip inside it
        assertEquals(1_000_000L, stretchBytes(listOf(Piece(4_000_000, 60_000, 300_000)), clip(120_000, 180_000).keptParts()))
    }

    @Test fun aSizeThatCannotBeKnownIsLeftOut() {
        assertNull(stretchBytes(emptyList(), clip(0, 1000).keptParts()))
        assertNull("none of the clip is in the file", stretchBytes(listOf(piece(5)), clip(0, 1000).keptParts()))
        assertNull("a file of unknown length", stretchBytes(listOf(Piece(1000, 0, 0)), clip(0, 1000).keptParts()))
        assertEquals("Sound", sizeLine("Sound", null))
        assertEquals("Video", sizeLine("Video", 0))
        assertEquals("Sound · 42 MB", sizeLine("Sound", 42_300_000))
        assertEquals("Video · 512 kB", sizeLine("Video", 512_000))
    }

    @Test fun thePlaceSaysFoldersAndName() {
        val root = "/storage/emulated/0"
        assertEquals("Phone storage › OBS Director › Videos › Clip 2.mp4",
            SavedFiles.placeWords(root, "$root/OBS Director/Videos/Clip 2.mp4", "OBS Director › Videos", "Clip 2.mp4"))
        assertEquals("Phone storage › Download › OBS Director › Clips › a.m4a",
            SavedFiles.placeWords(root, "$root/Download/OBS Director/Clips/a.m4a", "Download › OBS Director › Clips", "a.m4a"))
        assertEquals("no path to tell: the folder's words and the name", "My card › OBS Director › Clips › a.m4a",
            SavedFiles.placeWords(root, null, "My card › OBS Director › Clips", "a.m4a"))
    }

    @Test fun aSavedClipKnowsWhenItWasCutSince() {
        val saved = SavedClips.cutOf(clip(1000, 9000))
        assertEquals(saved, SavedClips.cutOf(clip(1000, 9000).copy(note = "New name", favourite = true)))
        assertNotEquals(saved, SavedClips.cutOf(clip(1000, 8000)))
        assertNotEquals(saved, SavedClips.cutOf(clip(1000, 9000, Skip(2000, 3000))))
    }

    @Test fun aVideoWithNoFileLeftOnThePhoneSaysWhatThePcHas() {
        val work = File.createTempFile("video", ".mp4").apply { writeBytes(ByteArray(2000)); deleteOnExit() }
        val video = PhoneVideo("a.mkv", "c", "j", quality = "full", path = work.path, savedUri = "file:/gone.mp4")
        val job = VideoJob("j", "a.mkv", "c", 1, "", "", "", "done", 1.0, "", "", 0, video = VideoInfo(1920, 1080, bytes = 380_000_000))
        assertEquals(FileFacts("Video · 2 kB", VIDEO_IN_APP), videoFacts(video, job) { null })
        work.delete()
        assertEquals(FileFacts("Video · 380 MB", ON_PC), videoFacts(video, job) { null })
        assertNull("the PC has none either", videoFacts(video, null) { null })
        assertNull("not finished there", videoFacts(video, job.copy(state = "waiting")) { null })
        assertEquals(FileFacts("Video · 5 MB", "there"), videoFacts(video, job) { SavedFiles.There("there", 5_000_000) })
    }

    @Test fun aMoveThatCouldNotBeWrittenDownCanBeTriedAgain() {
        val disk = FailingPrefs(mutableMapOf("a:c" to "file:/old.m4a\n0-1000"))
        SavedClips.load(disk)
        disk.works = false
        assertFalse(SavedClips.move(listOf("file:/old.m4a"), "file:/new.m4a"))
        assertEquals("file:/old.m4a", SavedClips.saved.value.getValue("a:c").address)
        disk.works = true
        assertTrue(SavedClips.move(listOf("file:/old.m4a"), "file:/new.m4a"))
        assertEquals("file:/new.m4a\n0-1000", disk.kept["a:c"])
        assertEquals(SavedClips.Saved("file:/new.m4a", "0-1000"), SavedClips.saved.value["a:c"])
    }

    /** Preferences whose writing can be made to fail: [kept] is what is on the disk. Only what [SavedClips] uses. */
    private class FailingPrefs(val kept: MutableMap<String, String>) : SharedPreferences by unused() {
        var works = true
        override fun getAll(): Map<String, *> = kept.toMap()
        override fun edit(): SharedPreferences.Editor {
            val put = HashMap<String, String>()
            return object : SharedPreferences.Editor by unused() {
                override fun putString(key: String, value: String?): SharedPreferences.Editor { put[key] = value!!; return this }
                override fun commit(): Boolean { if (works) kept.putAll(put); return works }
            }
        }
    }
}

/** An interface nothing may call. */
private inline fun <reified T> unused(): T =
    java.lang.reflect.Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, m, _ -> error("not used: ${m.name}") } as T
