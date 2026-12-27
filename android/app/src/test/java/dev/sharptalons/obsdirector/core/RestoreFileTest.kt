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

    private val second = "OBS Director restore file (new list).zip"
    private fun held(o: RestoreFile.Outcome) = o is RestoreFile.Outcome.Saved && o.held || o is RestoreFile.Outcome.Same && o.held
    private fun since(vararg ids: String) = listOf(rec("session-new", *ids.map { clip(it) }.toTypedArray()))

    @Test fun never_replaced_by_an_empty_list_after_the_data_was_cleared() {
        keep(many(40))
        assertTrue(held(keep(emptyList(), now = noon + 1000)))
        assertEquals(40, clipsIn(RestoreFile.MAIN))
        assertFalse(File(folder, second).exists())
    }

    @Test fun what_is_made_since_goes_to_a_second_file() {
        keep(many(40))
        assertTrue(held(keep(since("n1", "n2"), now = noon + 1000)))
        assertEquals(40, clipsIn(RestoreFile.MAIN))
        assertEquals(2, clipsIn(second))
        assertTrue(held(keep(since("n1", "n2", "n3"), now = noon + 2000)))
        assertEquals(3, clipsIn(second))
        // both are listed, and offered
        val found = RestoreFile.found(listOf(shelf))
        assertTrue(found.any { it.name == second })
        assertEquals(40, RestoreFile.offer(found, since("n1", "n2", "n3"), Deleted())!!.clips)
        // and a rescue takes from both
        assertEquals(43, RestoreFile.forRescue(found).sumOf { c -> c.recordings.sumOf { it.clips.size } })
    }

    @Test fun cleared_twice_the_second_file_is_left_alone_too() {
        keep(many(40))
        keep(since("n1"), now = noon + 1000)
        keep(listOf(rec("session-later", clip("m1"))), now = noon + 2000)
        assertEquals(40, clipsIn(RestoreFile.MAIN))
        assertEquals(1, clipsIn(second))
        assertEquals("n1", read(second).recordings.single().clips.single().id)
        assertEquals("m1", read("OBS Director restore file (new list 2).zip").recordings.single().clips.single().id)
    }

    @Test fun once_the_old_ones_are_back_there_is_one_main_file() {
        keep(many(40))
        keep(since("n1"), now = noon + 1000)
        assertFalse(held(keep(many(40) + since("n1"), now = noon + 2000)))
        assertEquals(41, clipsIn(RestoreFile.MAIN))
        assertFalse(File(folder, second).exists())
    }

    @Test fun a_single_clip_is_kept_too() {
        keep(many(1))
        keep(emptyList())
        assertEquals(1, clipsIn(RestoreFile.MAIN))
    }

    private fun allGone(n: Int) = Deleted((0 until n).map { "c$it" }.toSet(), setOf("session-a"))

    @Test fun what_was_there_before_delete_all_stays_until_there_are_new_clips() {
        keep(many(5))
        keep(many(6), now = noon + 1000)
        keep(emptyList(), allGone(6), noon + 2000)
        assertEquals(6, clipsIn(RestoreFile.PREVIOUS))
        // another save with nothing new: a session begun, say
        keep(listOf(rec("session-b")), allGone(6), noon + 3000)
        assertEquals(6, clipsIn(RestoreFile.PREVIOUS))
        keep(listOf(rec("session-b", clip("n1"))), allGone(6), noon + 4000)
        assertEquals(6, clipsIn(RestoreFile.PREVIOUS))
        keep(listOf(rec("session-b", clip("n1"), clip("n2"))), allGone(6), noon + 5000)
        assertEquals(1, clipsIn(RestoreFile.PREVIOUS))
    }

    @Test fun delete_all_while_the_old_ones_wait_keeps_the_new_ones_too() {
        keep(many(40))
        keep(since("n1"), now = noon + 1000)
        keep(listOf(rec("session-new")), Deleted(clips = setOf("n1")), noon + 2000)
        assertEquals(40, clipsIn(RestoreFile.MAIN))
        assertEquals(1, clipsIn("OBS Director restore file (new list, previous).zip"))
    }

    // ------------------------------------------------------------- reading only what changed, and tidying

    private class Counting(private val of: Shelf) : Shelf by of {
        var reads = 0
        override fun read(name: String): ByteArray? { reads++; return of.read(name) }
    }

    @Test fun a_file_is_read_only_when_it_changed() {
        val counting = Counting(shelf)
        fun go(n: Int, at: Long) = RestoreFile.keep(listOf(counting), RestoreFile.Contents(many(n)), at)
        go(3, noon)
        go(4, noon + 1000)
        counting.reads = 0
        go(4, noon + 2000)
        RestoreFile.found(listOf(counting))
        assertEquals(0, counting.reads)
        // one written by someone else is read
        File(folder, RestoreFile.MAIN).writeText("not a zip")
        RestoreFile.found(listOf(counting))
        assertEquals(1, counting.reads)
    }

    @Test fun its_own_leftovers_are_tidied_and_nothing_else() {
        keep(many(3))
        val main = File(folder, RestoreFile.MAIN).readBytes()
        val other = File(folder, "OBS Director restore file (1).zip").apply { writeBytes(main) }
        val half = File(folder, "OBS Director restore file (writing).zip").apply { writeText("half") }
        val temp = File(folder, RestoreFile.MAIN + ".tmp").apply { writeText("half") }
        val mine = listOf("OBS Director restore file (1) mine.zip", "OBS Director restore file copy.zip", "notes (1).zip", "OBS Director restore file (10).zip")
            .map { File(folder, it).apply { writeText("mine") } }
        keep(many(4), now = noon + 1000)
        assertFalse(other.exists()); assertFalse(half.exists()); assertFalse(temp.exists())
        assertTrue(mine.all { it.exists() })
    }

    @Test fun a_numbered_copy_with_clips_the_app_lacks_is_not_tidied() {
        keep(many(30))
        val other = File(folder, "OBS Director restore file (1).zip").apply { writeBytes(File(folder, RestoreFile.MAIN).readBytes()) }
        keep(since("n1"), now = noon + 1000)
        assertTrue(other.exists())
    }

    @Test fun a_part_far_too_big_is_not_read() {
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("meta.json")); z.write(ByteArray(200_000) { ' '.code.toByte() }); z.write("{}".toByteArray()); z.closeEntry()
            z.putNextEntry(java.util.zip.ZipEntry("backup.json")); z.write("[]".toByteArray()); z.closeEntry()
        }
        assertNull(RestoreFile.unpack(out.toByteArray().inputStream()))
    }

    @Test fun how_often_it_is_written() {
        assertEquals(3_000, RestoreFile.waitMs(0, live = false, now = noon))
        assertEquals(120_000, RestoreFile.waitMs(noon, live = false, now = noon))
        assertEquals(600_000, RestoreFile.waitMs(noon, live = true, now = noon))
    }

    @Test fun photos_of_the_newest_projects_first_within_the_room() {
        fun project(n: Int) = StudioProject(key = "r|c$n|x", updatedAt = n.toLong(), shots = listOf(Shot("/m/photo-$n.jpg")))
        val got = RestoreFile.smallPhotos(listOf(project(1), project(3), project(2)), room = 700_000) { RestoreFile.Photo(300_000) { ByteArray(300_000) } }
        assertEquals(listOf("photo-3.jpg", "photo-2.jpg"), got.keys.toList())
    }

    @Test fun a_day_copy_has_no_photos_and_the_main_file_is_the_one_listed() {
        RestoreFile.keep(listOf(shelf), RestoreFile.Contents(many(3), media = mapOf("a.jpg" to RestoreFile.Photo(9) { ByteArray(9) })), noon)
        assertEquals(1, read(RestoreFile.MAIN).media.size)
        val day = names().single { Regex(".* \\d{4}-\\d{2}-\\d{2}\\.zip").matches(it) }
        assertEquals(0, read(day).media.size)
        assertEquals(3, clipsIn(day))
        assertEquals(listOf(RestoreFile.MAIN), RestoreFile.found(listOf(shelf)).map { it.name })
    }

    @Test fun a_main_file_that_cannot_be_read_is_put_aside_not_lost() {
        val odd = ByteArray(500) { it.toByte() }
        File(folder, RestoreFile.MAIN).writeBytes(odd)
        keep(many(2)); keep(many(3), now = noon + 60_000)
        assertEquals(3, clipsIn(RestoreFile.MAIN))
        assertTrue(odd.contentEquals(File(folder, RestoreFile.UNREADABLE).readBytes()))
    }

    @Test fun another_folders_main_file_with_clips_the_app_lacks_is_not_written_over() {
        val first = File(folder, "first").apply { mkdirs() }
        val full = object : Shelf by FileShelf(first) { override fun write(name: String, bytes: ByteArray) = false }
        FileShelf(first).write(RestoreFile.MAIN, RestoreFile.pack(RestoreFile.Contents(many(1)), noon))
        val second = File(folder, "second").apply { mkdirs() }
        FileShelf(second).write(RestoreFile.MAIN, RestoreFile.pack(RestoreFile.Contents(many(5)), noon - 60_000))
        RestoreFile.keep(listOf(full, FileShelf(second)), RestoreFile.Contents(many(2)), noon + 60_000)
        assertEquals(5, File(second, RestoreFile.MAIN).inputStream().use(RestoreFile::unpack)!!.recordings.sumOf { it.clips.size })
        assertTrue(second.list()!!.any { "new list" in it })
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
        assertTrue(held(keep(since("n1"), now = noon + 1000)))
        assertEquals("not a zip", File(folder, RestoreFile.MAIN).readText())
    }

    @Test fun found_files_newest_first_without_repeats() {
        keep(many(3))
        keep(many(4), now = noon + 1000)
        val found = RestoreFile.found(listOf(shelf))
        assertEquals(listOf(4, 3), found.map { it.meta.clips })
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
        assertTrue(RescueRun.local(dir, { null }, saved = listOf(saved)))
        assertEquals("the real note", ClipStore.recordings.value.single().clips.single().note)
    }

    // ------------------------------------------------------------- what an earlier version wrote wrongly

    private val obsFile = "2026-03-07 10-00-00.mkv"
    private fun holding(vararg clips: Clip) = rec("session-a", *clips).copy(startedAt = 1_800_000_000_000L, obs = listOf(ObsSpan(obsFile, 0, 60_000, 0)))
    private fun wrong(vararg clips: Clip) = Recording(obsFile, noon, durationMs = 9000, clips = clips.toList(), rebuilt = true, audioFile = "gone.aac")

    @Test fun a_clip_already_in_its_session_is_not_doubled_and_the_emptied_entry_stays_gone() {
        store()
        ClipStore.importClips(listOf(holding(clip("c0"))))
        assertEquals(RestoreFile.Restored(0, 0), ClipStore.restore(listOf(wrong(clip("c0"))), Deleted(), bringBack = false))
        assertEquals(listOf("session-a"), ClipStore.recordings.value.map { it.file })
        // known by the id it went by, too
        assertEquals(0, ClipStore.restore(listOf(wrong(clip("booth-1").copy(was = "c0"))), Deleted(), bringBack = false).recordings)
        // an ordinary backup doubles nothing either
        assertEquals(0, ClipStore.importClips(listOf(wrong(clip("c0")))))
        assertEquals(1, ClipStore.recordings.value.size)
    }

    @Test fun what_is_restored_is_put_right_at_once() {
        val dir = store()
        val from = RestoreFile.Contents(listOf(holding(), wrong(clip("c0").copy(rebuilt = true)).copy(audioFile = null)))
        RestoreFile.apply(dir, from, bringBack = false)
        val r = ClipStore.recordings.value.single()
        assertEquals("session-a", r.file)
        assertEquals("c0", r.clips.single().id)
    }

    // ------------------------------------------------------------- sound from the PC

    @Test fun a_clip_without_sound_is_cut_from_the_obs_copy() {
        val r = rec("session-a").copy(obs = listOf(ObsSpan("a.mkv", 5_000, 40_000, 2_000, alignMs = 100.0)))
        val got = RestoreFile.obsSound(r, Clip("c", 10_000, 20_000)) { "/aac/a.m4a" }.single()
        assertEquals("/aac/a.m4a", got.path)
        // session time the copy's start stands for
        assertEquals(5_000L - 2_000 - 100, got.startsAt)
        // within what OBS recorded
        assertEquals(5_000L to 30_000L, got.fromMs to got.toMs)
        assertTrue(RestoreFile.obsSound(r, Clip("c", 50_000, 60_000)) { "/aac/a.m4a" }.isEmpty())
        assertTrue(RestoreFile.obsSound(r, Clip("c", 10_000, 20_000)) { null }.isEmpty())
    }

    @Test fun a_clip_over_two_recordings_asks_for_both_and_takes_both() {
        val r = rec("session-a").copy(obs = listOf(ObsSpan("a.mkv", 0, 15_000, 0), ObsSpan("b.mkv", 16_000, 60_000, 0)))
        val c = Clip("c", 12_000, 40_000)
        assertEquals(listOf("a.mkv", "b.mkv"), RestoreFile.obsFiles(r, c))
        val got = RestoreFile.obsSound(r, c) { "/aac/$it" }
        assertEquals(listOf("/aac/a.mkv" to (2_000L to 15_000L), "/aac/b.mkv" to (16_000L to 50_000L)), got.map { it.path to (it.fromMs to it.toMs) })
    }

    @Test fun getting_sound_never_waits_for_something_that_cannot_happen() {
        val files = listOf("a", "b")
        fun state(a: String, b: String, there: Boolean = true, failed: Boolean = false) =
            RestoreFile.sound(files, { if (it == "a") a else b }, { there }, failed)
        assertEquals(RestoreFile.Sound.NOT_RECORDED, RestoreFile.sound(emptyList(), { Sync.NONE }, { true }, false))
        assertEquals(RestoreFile.Sound.ASK, state(Sync.SYNCED, Sync.NONE))
        assertEquals(RestoreFile.Sound.COMING, state(Sync.SYNCED, Sync.FETCHING))
        assertEquals(RestoreFile.Sound.FAILED, state(Sync.FAILED, Sync.FETCHING))
        assertEquals(RestoreFile.Sound.ADD, state(Sync.SYNCED, Sync.SYNCED))
        assertEquals(RestoreFile.Sound.ADD, state(Sync.SYNCED, Sync.GONE))
        assertEquals(RestoreFile.Sound.GONE, state(Sync.GONE, Sync.GONE))
        assertEquals(RestoreFile.Sound.FAILED, state(Sync.SYNCED, Sync.SYNCED, there = false))
        assertEquals(RestoreFile.Sound.FAILED, state(Sync.SYNCED, Sync.SYNCED, failed = true))
    }

    @Test fun words_for_what_came_back() {
        assertEquals("Restored 128 clips. 128 have no sound on this phone.", RestoreFile.restoredWords(RestoreFile.Restored(49, 128), 128))
        assertEquals("Restored 1 clip.", RestoreFile.restoredWords(RestoreFile.Restored(0, 1), 0))
        assertEquals("Restored 1 clip. It has no sound on this phone.", RestoreFile.restoredWords(RestoreFile.Restored(0, 1), 1))
        assertEquals("Restored 2 recordings.", RestoreFile.restoredWords(RestoreFile.Restored(2, 0), 0))
        assertEquals("Nothing new: this phone has it all already.", RestoreFile.restoredWords(RestoreFile.Restored(0, 0), 0))
    }
}
