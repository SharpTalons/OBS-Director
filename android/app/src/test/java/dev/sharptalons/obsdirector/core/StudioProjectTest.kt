package dev.sharptalons.obsdirector.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class StudioProjectTest {
    private val json = StudioProjects.json

    private fun full() = StudioProject(
        key = "rec.mkv|c1", kind = StudioProject.VIDEO, clipStart = 1_000, clipEnd = 61_000, clipSkips = listOf(Skip(5_000, 6_000)),
        parts = listOf(VideoPart("/v/a.mp4", 0, 2_000), VideoPart("/v/a.mp4", 2_000, 62_000, fileMs = 1_000), VideoPart("", 5, 9, 5, still = true)),
        words = listOf(WordBlock("w", "lower", "Pastor Sam", line2 = "Welcome", look = "white", fromMs = 0, toMs = 4_000, x = 0.2f, y = 0.8f, scale = 1.5f)),
        shots = listOf(Shot("/m/photo-1.jpg", 2f, 0.5f, -0.25f)),
        photos = listOf(PhotoBlock("p", "/m/photo-2.jpg", look = "full", fromMs = 1_000, toMs = 3_000)),
        music = StudioExport.Music("/m/song-1.mp3", "Song", 180_000, startMs = 4_000, only = true, volume = 0.5f, duck = false, fade = false),
        shape = StudioExport.Shape.SQUARE, fill = false, zoom = false, between = StudioExport.Between.FADE, soundVolume = 1.4f,
        cover = "/m/photo-1.jpg", layers = listOf(LayerOf(1, StudioLayerKind.WORDS), LayerOf(2, StudioLayerKind.MUSIC)),
        fileName = "Sunday", small = true, playheadMs = 12_345, dirty = true, updatedAt = 99,
    )

    @Test fun roundTrips() {
        val p = full()
        assertEquals(p, json.decodeFromString<StudioProject>(json.encodeToString(p)))
        // a project with nothing in it too
        val empty = StudioProject(key = "k")
        assertEquals(empty, json.decodeFromString<StudioProject>(json.encodeToString(empty)))
    }

    @Test fun enumsAreSavedByName() {
        val text = json.encodeToString(full())
        assertTrue(text, text.contains("\"shape\":\"SQUARE\""))
        assertTrue(text.contains("\"between\":\"FADE\""))
        assertTrue(text.contains("\"kind\":\"MUSIC\""))
    }

    @Test fun missingFieldsTakeTheirDefaults() {
        val p = json.decodeFromString<StudioProject>("""{"key":"k"}""")
        assertEquals(StudioProject(key = "k"), p)
        assertNull(p.shape); assertNull(p.music); assertTrue(p.fill); assertEquals(1f, p.soundVolume, 0f)
        assertEquals(StudioProject.SOUND, p.kind)
        // a word saved before words could be placed
        val w = json.decodeFromString<WordBlock>("""{"id":"1","kind":"title","text":"Hi","fromMs":0,"toMs":1000}""")
        assertEquals(-1f, w.x, 0f); assertEquals(-1f, w.y, 0f); assertEquals(1f, w.scale, 0f)
    }

    @Test fun unknownFieldsAndValuesDoNotStopItLoading() {
        val p = json.decodeFromString<StudioProject>("""{"key":"k","madeIn":"a later version","shape":"HEXAGON","between":"WIPE",
            "layers":[{"id":3,"kind":"HOLOGRAM","extra":true}],"parts":[{"path":"","fromMs":0,"toMs":5000,"later":1}]}""")
        assertNull(p.shape)
        assertEquals(StudioExport.Between.DISSOLVE, p.between)
        assertEquals(StudioLayerKind.WORDS, p.layers.single().kind)
        assertEquals(5_000L, p.lengthMs)
    }

    @Test fun aSavedVideoWithoutTheNewFieldsStillLoads() {
        val old = """[{"obsFile":"a.mkv","clipId":"c","job":"j","quality":"720","path":"/v.mp4",
            "words":[{"id":"1","kind":"text","text":"x","fromMs":0,"toMs":900}],"parts":[{"path":"/v.mp4","fromMs":0,"toMs":9000,"fileMs":5}]}]"""
        val v = Json { ignoreUnknownKeys = true }.decodeFromString<List<PhoneVideo>>(old).single()
        assertEquals(emptyList<Skip>(), v.cutOut)
        assertEquals(-1f, v.words.single().x, 0f)
    }

    @Test fun savedProjectsAreKeptLoadedAndDeleted() { runBlocking {
        val dir = Files.createTempDirectory("studio").toFile()
        StudioProjects.initIn(dir)
        val p = full()
        StudioProjects.save(p)
        assertEquals(p, StudioProjects.load(p.key))     // at once, before it's written
        StudioProjects.flush()
        assertTrue(dir.listFiles { f -> f.name.endsWith(".json") }!!.size == 1)
        assertEquals(0, dir.listFiles { f -> f.name.endsWith(".tmp") }!!.size)
        // the newest of several quick saves stays
        for (i in 1..20) StudioProjects.save(p.copy(playheadMs = i.toLong()))
        StudioProjects.flush()
        assertEquals(20L, StudioProjects.load(p.key)!!.playheadMs)
        assertEquals(setOf(p.key), StudioProjects.dirtyKeys.value)
        StudioProjects.save(p.copy(dirty = false))
        assertEquals(emptySet<String>(), StudioProjects.dirtyKeys.value)
        assertNull(StudioProjects.load("nothing|here"))
        StudioProjects.delete(p.key)
        StudioProjects.flush()
        assertNull(StudioProjects.load(p.key))
        dir.deleteRecursively()
    } }

    @Test fun pruneRemovesProjectsOfGoneClipsAndUnusedMedia() { runBlocking {
        val dir = Files.createTempDirectory("studio").toFile()
        StudioProjects.initIn(dir)
        val media = StudioProjects.mediaFolder()!!
        val used = File(media, "photo-used.jpg").apply { writeText("x") }
        val unused = File(media, "photo-unused.jpg").apply { writeText("x") }
        StudioProjects.save(StudioProject(key = "a|1", shots = listOf(Shot(used.path))))
        StudioProjects.save(StudioProject(key = "a|2"))
        StudioProjects.save(StudioProject(key = "a|booth-9"))
        StudioProjects.flush()
        // media newer than the age given is never touched (an undo may want it)
        StudioProjects.prune(setOf("a|1"), keep = { it.contains("booth-") })
        StudioProjects.flush()
        assertTrue(unused.exists())
        assertNotNull(StudioProjects.load("a|1")); assertNotNull(StudioProjects.load("a|booth-9"))
        assertNull(StudioProjects.load("a|2"))
        StudioProjects.prune(setOf("a|1"), keep = { it.contains("booth-") }, olderThanMs = -1)
        StudioProjects.flush()
        assertTrue(used.exists()); assertFalse(unused.exists())
        dir.deleteRecursively()
    } }

    @Test fun anUnreadableFileIsLeftAlone() { runBlocking {
        val dir = Files.createTempDirectory("studio").toFile()
        StudioProjects.initIn(dir)
        val broken = File(dir, "broken.json").apply { writeText("{ not json") }
        StudioProjects.prune(emptySet())
        StudioProjects.flush()
        assertTrue(broken.exists())
        dir.deleteRecursively()
    } }
}
