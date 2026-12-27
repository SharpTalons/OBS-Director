package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipInputStream

class RestoreFileTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var folder: File
    private lateinit var shelf: Shelf

    @Before fun setUp() {
        folder = tmp.newFolder("Backup")
        shelf = FileShelf(folder)
    }

    private val day = 86_400_000L
    private val noon = 1_800_000_000_000L

    private fun clip(id: String, note: String = "") = Clip(id, 1000, 9000, note = note, createdAt = 1, ownFile = "s-$id-1234567.m4a")
    private fun rec(file: String, vararg clips: Clip) = Recording(file = file, startedAt = 5, durationMs = 60_000, session = true,
        envelope = List(600) { 0.5f }, segments = listOf(AudioSeg("$file-000.aac", 0, 60_000)), clips = clips.toList())
    private fun many(n: Int) = listOf(rec("session-a", *Array(n) { clip("c$it") }))

    private fun keep(recs: List<Recording>, deleted: Deleted = Deleted(), now: Long = noon) =
        RestoreFile.keep(listOf(shelf), RestoreFile.Contents(recs, deleted), now)

    private fun read(name: String) = File(folder, name).inputStream().use(RestoreFile::unpack)!!
    private fun clipsIn(name: String) = read(name).recordings.sumOf { it.clips.size }
    private fun names() = folder.list()!!.sorted()

    @Test fun holds_everything_but_the_sound_and_the_loudness() {
        val quiet = rec("session-b")
        val deleted = Deleted(clips = setOf("gone"))
        val project = StudioProject(key = "session-a|c1|x", name = "Short")
        val spans = many(2).map { it.copy(obs = listOf(ObsSpan("a.mkv", 0, 60_000, 0))) }
        RestoreFile.keep(listOf(shelf), RestoreFile.Contents(spans + quiet, deleted, listOf(project)), noon)
        val got = read(RestoreFile.MAIN)
        assertEquals(listOf("session-a", "session-b"), got.recordings.map { it.file })
        assertEquals(2, got.meta.recordings)
        assertEquals(2, got.meta.clips)
        assertEquals(noon, got.meta.savedAt)
        assertEquals("a.mkv", got.recordings[0].obs.single().file)
        assertTrue(got.recordings.all { it.envelope.isEmpty() })
        assertEquals(deleted, got.deleted)
        assertEquals("Short", got.projects.single().name)
        val entries = ArrayList<String>()
        ZipInputStream(File(folder, RestoreFile.MAIN).inputStream()).use { z -> generateSequence { z.nextEntry }.forEach { entries += it.name } }
        // what Restore from a backup reads, and no sound
        assertTrue("backup.json" in entries)
        assertTrue(entries.none { it.endsWith(".m4a") || it.endsWith(".aac") })
    }

    @Test fun small_enough_for_a_year_of_clips() {
        val recs = (0 until 50).map { r -> rec("session-$r", *Array(3) { clip("c$r-$it", "A note about the choir and the second verse") }) }
        keep(recs)
        assertTrue(File(folder, RestoreFile.MAIN).length() < 300_000)
    }

    @Test fun the_version_before_is_kept() {
        keep(many(3))
        keep(many(4))
        assertEquals(4, clipsIn(RestoreFile.MAIN))
        assertEquals(3, clipsIn(RestoreFile.PREVIOUS))
        assertTrue(names().none { it.endsWith(".tmp") })
    }

    @Test fun nothing_is_written_when_nothing_changed() {
        keep(many(3))
        assertEquals(RestoreFile.Outcome.Same(noon), keep(many(3), now = noon + 5000))
        assertEquals(noon, read(RestoreFile.MAIN).meta.savedAt)
    }

    @Test fun one_a_day_for_seven_days_and_only_its_own_go() {
        File(folder, "my holiday.zip").writeText("mine")
        File(folder, "OBS Director restore file of mine.zip").writeText("mine")
        for (i in 0 until 12) keep(many(i + 1), now = noon + i * day)
        val dated = names().filter { Regex("OBS Director restore file \\d{4}-\\d{2}-\\d{2}\\.zip").matches(it) }
        assertEquals(7, dated.size)
        assertEquals(12, clipsIn(dated.last()))
        assertEquals(6, clipsIn(dated.first()))
        assertTrue(File(folder, "my holiday.zip").exists())
        assertTrue(File(folder, "OBS Director restore file of mine.zip").exists())
    }

    @Test fun the_day_keeps_its_fullest() {
        keep(many(5))
        keep(emptyList(), Deleted(clips = (0 until 5).map { "c$it" }.toSet(), entries = setOf("session-a")), noon + 1000)
        assertEquals(0, clipsIn(RestoreFile.MAIN))
        assertEquals(5, clipsIn(names().single { Regex(".* \\d{4}-\\d{2}-\\d{2}\\.zip").matches(it) }))
    }

    @Test fun never_replaced_by_an_empty_list_after_the_data_was_cleared() {
        keep(many(40))
        val out = keep(emptyList(), now = noon + 1000)
        assertEquals(RestoreFile.Outcome.Blocked(40, noon), out)
        assertEquals(40, clipsIn(RestoreFile.MAIN))
        // nor by the few made since
        assertTrue(keep(listOf(rec("session-new", clip("n1"), clip("n2"))), now = noon + 2000) is RestoreFile.Outcome.Blocked)
        assertEquals(40, clipsIn(RestoreFile.MAIN))
    }

    @Test fun a_single_clip_is_kept_too() {
        keep(many(1))
        assertTrue(keep(emptyList()) is RestoreFile.Outcome.Blocked)
    }

    @Test fun what_the_person_deleted_may_go() {
        keep(many(40))
        val kept = listOf(rec("session-a", *Array(5) { clip("c$it") }))
        assertTrue(keep(kept, Deleted(clips = (5 until 40).map { "c$it" }.toSet())) is RestoreFile.Outcome.Saved)
        assertEquals(5, clipsIn(RestoreFile.MAIN))
    }

    @Test fun a_clip_the_pc_renamed_is_not_lost() {
        keep(many(3))
        val renamed = listOf(rec("session-a", *Array(3) { clip("booth-$it").copy(was = "c$it") }))
        assertTrue(keep(renamed) is RestoreFile.Outcome.Saved)
    }

    @Test fun a_broken_newest_file_leaves_the_older_one_as_the_measure() {
        keep(many(30))
        keep(many(31))
        File(folder, RestoreFile.MAIN).writeText("not a zip")
        assertTrue(keep(emptyList(), now = noon + 1000) is RestoreFile.Outcome.Blocked)
    }

    @Test fun found_files_newest_first_without_repeats() {
        keep(many(3))
        keep(many(4), now = noon + 1000)
        val found = RestoreFile.found(listOf(shelf))
        assertEquals(listOf(4, 3), found.map { it.contents.meta.clips })
    }

    @Test fun the_one_to_offer_is_the_one_with_most_that_is_missing() {
        keep(many(30))
        keep(many(31), now = noon + 1000)
        val found = RestoreFile.found(listOf(shelf))
        assertEquals(31, RestoreFile.offer(found, emptyList(), Deleted())!!.clips)
        assertNull(RestoreFile.offer(found, many(31), Deleted()))
        // what was deleted is not offered
        assertNull(RestoreFile.offer(found, emptyList(), Deleted((0 until 31).map { "c$it" }.toSet(), setOf("session-a"))))
    }

    // ------------------------------------------------------------- getting it back

    private fun store(): File {
        val dir = tmp.newFolder("files")
        ClipStore.init(dir)
        return dir
    }

    @Test fun restore_adds_what_is_missing_and_replaces_nothing() {
        store()
        ClipStore.importClips(listOf(rec("session-a", clip("c0", "as it is now"))))
        val file = listOf(rec("session-a", clip("c0", "old"), clip("c1", "back")), rec("session-b"))
        val got = ClipStore.restore(file, Deleted(), bringBack = false)
        assertEquals(RestoreFile.Restored(1, 1), got)
        val all = ClipStore.recordings.value.flatMap { it.clips }
        assertEquals(listOf("as it is now", "back"), all.map { it.note }.sorted())
        assertEquals(2, ClipStore.recordings.value.size)
        // twice is nothing
        assertEquals(RestoreFile.Restored(0, 0), ClipStore.restore(file, Deleted(), bringBack = false))
    }

    @Test fun deleted_clips_come_back_only_when_asked_for() {
        store()
        ClipStore.importClips(many(3))
        ClipStore.removeClip("session-a", "c1")
        assertEquals(0, ClipStore.restore(many(3), Deleted(), bringBack = false).clips)
        assertEquals(1, ClipStore.restore(many(3), Deleted(), bringBack = true).clips)
        assertFalse("c1" in ClipStore.deleted.clips)
    }

    @Test fun what_the_file_says_was_deleted_stays_deleted() {
        store()
        assertEquals(2, ClipStore.restore(many(3), Deleted(clips = setOf("c2")), bringBack = false).clips)
        assertTrue("c2" in ClipStore.deleted.clips)
    }

    @Test fun no_clip_claims_sound_that_is_not_there() {
        store()
        val c = clip("c0").copy(audioSource = "obs", repairedFile = "x.m4a", repairedToMs = 9000)
        ClipStore.restore(listOf(rec("session-a", c)), Deleted(), bringBack = false)
        val got = ClipStore.recordings.value.single().clips.single()
        assertEquals("" to "live", got.repairedFile to got.audioSource)
    }

    @Test fun a_session_without_clips_comes_back_from_an_ordinary_restore_too() {
        store()
        ClipStore.importClips(listOf(rec("session-b")))
        assertEquals("session-b", ClipStore.recordings.value.single().file)
    }

    @Test fun the_rescue_takes_the_restore_file_as_its_best_source() {
        val dir = store()
        File(dir, "clipaudio").mkdirs()
        val saved = RestoreFile.Contents(listOf(rec("session-a", clip("c0", "the real note"))), Deleted(clips = setOf("c9")))
        assertTrue(RescueRun.local(dir, { null }, saved = saved))
        assertEquals("the real note", ClipStore.recordings.value.single().clips.single().note)
    }

    // ------------------------------------------------------------- sound from the PC

    @Test fun a_clip_without_sound_is_cut_from_the_obs_copy() {
        val r = rec("session-a").copy(obs = listOf(ObsSpan("a.mkv", 5_000, 40_000, 2_000, alignMs = 100.0)))
        val got = RestoreFile.obsSound(r, Clip("c", 10_000, 20_000)) { "/aac/a.m4a" }!!
        assertEquals("/aac/a.m4a", got.path)
        // session time the copy's start stands for
        assertEquals(5_000L - 2_000 - 100, got.startsAt)
        // within what OBS recorded
        assertEquals(5_000L to 30_000L, got.fromMs to got.toMs)
        assertNull(RestoreFile.obsSound(r, Clip("c", 50_000, 60_000)) { "/aac/a.m4a" })
        assertNull(RestoreFile.obsSound(r, Clip("c", 10_000, 20_000)) { null })
    }

    @Test fun words_for_what_came_back() {
        assertEquals("Restored 128 clips. 128 have no sound on this phone.", RestoreFile.restoredWords(RestoreFile.Restored(49, 128), 128))
        assertEquals("Restored 1 clip.", RestoreFile.restoredWords(RestoreFile.Restored(0, 1), 0))
        assertEquals("Restored 1 clip. It has no sound on this phone.", RestoreFile.restoredWords(RestoreFile.Restored(0, 1), 1))
        assertEquals("Restored 2 recordings.", RestoreFile.restoredWords(RestoreFile.Restored(2, 0), 0))
        assertEquals("Nothing new: this phone has it all already.", RestoreFile.restoredWords(RestoreFile.Restored(0, 0), 0))
    }
}
