package dev.sharptalons.obsdirector.core

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SwapperTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var dir: File

    /** the app's end: nothing in the app catches it */
    private class Killed : Error()

    private inner class Host(override val codec: RawCodec = RawCodec()) : SwapHost {
        override val dir: File get() = this@SwapperTest.dir
        val synced = LinkedHashMap<String, ObsRecordingSync>()
        val copies = HashMap<String, File>()
        var free = Long.MAX_VALUE
        override var version = "1"
        var quiet: () -> Boolean = { true }
        val worked = ArrayList<Int?>()
        var paused = 0L
        override fun mayWork() = quiet()
        override fun pause(ms: Long) { paused += ms }
        override fun working(percent: Int?) { worked += percent }
        var following: (Recording) -> Unit = {}
        override fun switched(before: Recording, after: Recording) = following(after)
        val cut = ArrayList<String>()
        override fun cutClips(rec: Recording) { cut += rec.file }
        var takes = true
        val asked = ArrayList<String>()
        override suspend fun soundFor(rec: Recording, c: Clip): Boolean { asked += c.id; return takes }
        var killAt = ""
        var at: Map<String, () -> Unit> = emptyMap()
        val steps = ArrayList<String>()
        override fun syncs() = synced.toMap()
        override fun copyOf(file: String) = copies[file]?.takeIf { it.isFile && synced[file]?.state == Sync.SYNCED && synced[file]?.takenIn != true }
        override fun takeIn(file: String) { synced[file] = synced.getValue(file).copy(takenIn = true); copies[file]!!.delete() }
        override fun freeBytes() = free
        override fun step(name: String) {
            steps += name
            at[name]?.invoke()
            if (name == killAt) { killAt = ""; throw Killed() }
        }
        fun sync(file: String, copy: File, matches: Boolean = true) {
            synced[file] = ObsRecordingSync(file, Sync.SYNCED, sha256 = "x", trackMatchesLive = matches, localPath = copy.path)
            copies[file] = copy
        }
    }

    @Before fun start() {
        dir = temp.newFolder()
        ClipStore.init(dir)
        StudioProjects.initIn(File(dir, "studio"))
        Moved.clear()
        SessionSwap.state.value = emptyMap()
    }

    @After fun end() { SafeWrite.flush() }

    private fun keep(r: Recording) {
        ClipStore.startSession(r.file)
        ClipStore.update(r.file) { r }
    }
    private fun now(id: String = "session-1") = ClipStore.recordings.value.first { it.file == id }
    private fun pass(host: Host) = runBlocking { Swapper(host).pass() }
    private fun state(id: String = "session-1") = SessionSwap.states.value[id]
    private fun sounds() = ClipStore.sessionsDir.list()!!.toSet()

    /** the session's sound at session time [fromMs]..[toMs] is the mix as it was at [wall] */
    private fun assertSound(r: Recording, fromMs: Long, toMs: Long, wall: Long, within: Long = 0) {
        val file = File(ClipStore.sessionsDir, r.segments.single().name)
        val got = RawCodec().decode(file, fromMs.toDouble(), toMs.toDouble())!!
        val shift = (-within * 48..within * 48).firstOrNull { d -> (0 until 4_800).all { got[it * 2] == Mix.at(wall * 48 + it + d) } }
        assertTrue("sound at $fromMs isn't the mix at $wall", shift != null)
        val last = got.size / 2 - 4_800
        assertTrue((0 until 4_800).all { got[(last + it) * 2] == Mix.at(wall * 48 + last + it + shift!!) })
    }

    /** connected 0..150 s of the wall; OBS recorded 30..120 s */
    private fun simple(lag: (String, Long) -> Long = { _, _ -> 40L }) = Morning(dir, listOf(0L..149_999L), mapOf("a.mkv" to listOf(30_000L..119_999L)), lag)

    @Test fun obsSoundReplacesThePhonesWhereItRecorded() {
        val m = simple()
        val host = Host(RawCodec(delay = 2048))
        keep(m.session().copy(sessionGaps = listOf(Gap(50_000, 100), Gap(5_000, 20))))
        host.sync("a.mkv", m.copy("a.mkv"))
        pass(host)
        val r = now()
        assertNull(state())
        assertEquals(150_000L, r.durationMs)
        assertEquals(1, r.segments.size)
        assertEquals(setOf(r.segments.single().name), sounds()) // the old pieces are gone
        assertTrue(r.obs.single().swapped)
        assertEquals(40.0, r.obs.single().alignMs!!, 1.0)
        assertEquals(listOf(Gap(5_000, 20)), r.sessionGaps)
        assertEquals(1500, r.envelope.size)
        // the encoder's delay is left out: the file's 0 is the session's 0
        assertSound(r, 1_000, 2_000, 1_000)
        assertSound(r, 60_000, 61_000, 60_000, within = 1)
        assertSound(r, 140_000, 141_000, 140_000)
        assertTrue(host.synced.getValue("a.mkv").takenIn)
        assertFalse(host.copies.getValue("a.mkv").exists())
        assertEquals(Sync.SYNCED, host.synced.getValue("a.mkv").state)
        // and nothing more to do
        val name = r.segments.single().name
        pass(host)
        assertEquals(name, now().segments.single().name)
    }

    @Test fun aWifiDropIsFilledFromObs() {
        // out of range from 60 s to 100 s; OBS went on
        val m = Morning(dir, listOf(0L..59_999L, 100_000L..159_999L), mapOf("a.mkv" to listOf(10_000L..199_999L)))
        val host = Host()
        keep(m.session().copy(clips = listOf(Clip("over", 55_000, 65_000), Clip("after", 80_000, 90_000))))
        host.sync("a.mkv", m.copy("a.mkv"))
        assertEquals(120_000L, now().durationMs)
        pass(host)
        val r = now()
        assertEquals(160_000.0, r.durationMs.toDouble(), 2.0)
        assertSound(r, 65_000, 90_000, 65_000, within = 1) // the lost minutes
        assertSound(r, 130_000, 131_000, 130_000, within = 1) // and what came after, in its place
        val over = r.clips.first { it.id == "over" }
        assertEquals(50_000.0, over.lengthMs.toDouble(), 2.0)
        assertEquals(120_000.0, r.clips.first { it.id == "after" }.startMs.toDouble(), 2.0)
        assertEquals(1, r.obs.size)
        assertEquals(1, r.swapFills.size)
    }

    /** as [aWifiDropIsFilledFromObs], with the session's clock put on by the 40 s away; [before] of the start let go as silent */
    private fun away(m: Morning, before: Long = 0): Recording {
        val s = m.session()
        fun on(t: Long) = if (t >= 60_000) t + 40_000 else t
        val segments = s.segments.map { it.copy(startMs = on(it.startMs), endMs = on(it.startMs) + it.endMs - it.startMs) }
        return s.copy(durationMs = 160_000, obs = s.obs.map { it.copy(fromMs = on(it.fromMs), toMs = on(it.fromMs) + it.toMs - it.fromMs) },
            segments = segments.filter { it.startMs >= before }, away = listOf(Gap(60_000, 40_000)), sessionGaps = listOf(Gap(60_000, 40_000)),
            silence = Silence(fromMs = before, cutMs = before).takeIf { before > 0 }, envelope = List(1600) { 0.3f })
    }

    @Test fun timeAwayTheClockCountedIsFilledFromObs() {
        val m = Morning(dir, listOf(0L..59_999L, 100_000L..159_999L), mapOf("a.mkv" to listOf(10_000L..199_999L)))
        val host = Host()
        keep(away(m).copy(clips = listOf(Clip("after", 130_000, 140_000))))
        host.sync("a.mkv", m.copy("a.mkv"))
        pass(host)
        val r = now()
        assertEquals(160_000.0, r.durationMs.toDouble(), 2.0)
        assertSound(r, 65_000, 90_000, 65_000, within = 1)
        assertSound(r, 130_000, 131_000, 130_000, within = 1)
        assertEquals("clips don't move", 130_000.0, r.clips.single().startMs.toDouble(), 2.0)
        assertEquals(1, r.obs.size)
        assertTrue(r.sessionGaps.isEmpty())
    }

    @Test fun silenceLetGoAtTheStartIsNotWrittenBack() {
        val m = Morning(dir, listOf(0L..59_999L, 100_000L..159_999L), mapOf("a.mkv" to listOf(100_000L..149_999L)))
        val host = Host(RawCodec(delay = 2048))
        keep(away(m, before = 60_000))
        host.sync("a.mkv", m.copy("a.mkv"))
        pass(host)
        val r = now()
        assertNull(state())
        val seg = r.segments.single()
        assertEquals(60_000L to 160_000L, seg.startMs to seg.endMs)
        assertEquals(100_000L * 48 * 4, File(ClipStore.sessionsDir, seg.name).length())
        assertEquals(1600, r.envelope.size)
        assertEquals(60_000L, r.silence!!.fromMs)
    }

    @Test fun twoRecordingsGoInAndTheDropBetweenThemStays() {
        val m = Morning(dir, listOf(0L..59_999L, 100_000L..159_999L), mapOf("a.mkv" to listOf(10_000L..49_999L), "b.mkv" to listOf(110_000L..149_999L)))
        val host = Host()
        keep(m.session())
        host.sync("a.mkv", m.copy("a.mkv"))
        host.sync("b.mkv", m.copy("b.mkv"))
        pass(host)
        val r = now()
        assertEquals(120_000L, r.durationMs)
        assertEquals(listOf(true, true), r.obs.map { it.swapped })
        assertSound(r, 80_000, 81_000, 120_000, within = 1)
    }

    @Test fun itWaitsForEveryRecordingOfTheSession() {
        val m = Morning(dir, listOf(0L..99_999L), mapOf("a.mkv" to listOf(10_000L..39_999L), "b.mkv" to listOf(50_000L..89_999L)))
        val host = Host()
        keep(m.session())
        host.sync("a.mkv", m.copy("a.mkv"))
        host.synced["b.mkv"] = ObsRecordingSync("b.mkv", Sync.FETCHING)
        pass(host)
        assertEquals(3, now().segments.size.coerceAtLeast(3))
        assertNull(state())
        host.synced["b.mkv"] = ObsRecordingSync("b.mkv", Sync.FAILED)
        pass(host)
        assertEquals(listOf(true, false), now().obs.map { it.swapped })
    }

    @Test fun aLiveSessionWaitsTillItEnds() {
        val m = simple()
        val host = Host()
        keep(m.session().copy(live = true))
        host.sync("a.mkv", m.copy("a.mkv"))
        pass(host)
        assertEquals(SessionSwap.State.AfterSession, state())
        assertEquals(3, sounds().size)
        ClipStore.update("session-1") { it.copy(live = false) }
        pass(host)
        assertNull(state())
        assertEquals(1, sounds().size)
    }

    @Test fun anOffsetChangingHalfWayIsFollowed() {
        val m = simple { _, at -> if (at < 45_000) 40L else 140L }
        val host = Host()
        keep(m.session())
        host.sync("a.mkv", m.copy("a.mkv"))
        pass(host)
        val r = now()
        assertNull(state())
        assertEquals(2, r.obs.size)
        assertSound(r, 40_000, 41_000, 40_000, within = 1)
        assertSound(r, 110_000, 111_000, 110_000, within = 1)
    }

    private fun assertUntouched(before: Recording) {
        val r = now()
        assertEquals(before.segments, r.segments)
        assertEquals(before.clips, r.clips)
        assertEquals(before.durationMs, r.durationMs)
        assertEquals(before.segments.map { it.name }.toSet(), sounds())
    }

    @Test fun aRecordingThatCantBeLinedUpKeepsThePhonesSoundAndItsCopy() {
        val m = simple()
        val host = Host()
        keep(m.session())
        val before = now()
        val good = m.copy("a.mkv")
        val bytes = good.readBytes()
        host.sync("a.mkv", m.copy("a.mkv") { Mix.at(it + 1_000_000_000) })
        pass(host)
        assertEquals(SessionSwap.State.Failed(listOf("a.mkv"), "It couldn't be lined up with the phone's sound."), state())
        assertUntouched(before)
        assertTrue(host.copies.getValue("a.mkv").exists())
        assertTrue(now().obs.single().alignFailed)
        // the next try, with a copy that does
        good.writeBytes(bytes)
        SessionSwap.retry("session-1")
        pass(host)
        assertNull(state())
        assertTrue(now().obs.single().swapped)
    }

    @Test fun anotherTrackIsSaid() {
        val m = simple()
        val host = Host()
        keep(m.session())
        val before = now()
        host.sync("a.mkv", m.copy("a.mkv"), matches = false)
        pass(host)
        assertEquals(SessionSwap.State.Failed(listOf("a.mkv"), "OBS's track 1 isn't the mix the phone hears."), state())
        assertUntouched(before)
    }

    @Test fun noRoomSaysHowMuchIsNeeded() {
        val m = simple()
        val host = Host()
        host.free = 100L * 1024 * 1024
        keep(m.session())
        val before = now()
        host.sync("a.mkv", m.copy("a.mkv"))
        pass(host)
        assertEquals(SessionSwap.State.NoRoom(104), state())
        assertUntouched(before)
        host.free = Long.MAX_VALUE
        pass(host)
        assertNull(state())
    }

    @Test fun aNewSoundThatFailsItsCheckIsThrownAway() {
        val m = simple()
        // an encoder that loses a stretch
        val host = Host(object : RawCodec() {
            override fun encoder(out: File, bitRate: Int) = super.encoder(out, bitRate)?.let { e ->
                object : dev.sharptalons.obsdirector.audio.SoundOut {
                    var n = 0
                    override fun write(pcm: ShortArray, len: Int) = e.write(if (out.name.endsWith(".part") && n++ == 4) ShortArray(len) else pcm, len)
                    override fun finish() = e.finish()
                }
            }
        })
        keep(m.session())
        val before = now()
        host.sync("a.mkv", m.copy("a.mkv"))
        pass(host)
        assertEquals(SessionSwap.State.Failed(listOf("a.mkv"), "Part of the new sound is silent."), state())
        assertUntouched(before)
        assertTrue(host.copies.getValue("a.mkv").exists())
    }

    @Test fun killedAtEveryStepNothingIsLost() {
        for (step in listOf("built", "checked", "noted", "switched", "followed", "cleared")) {
            start()
            val m = simple()
            val host = Host()
            keep(m.session())
            host.sync("a.mkv", m.copy("a.mkv"))
            host.killAt = step
            runCatching { pass(host) }
            assertTrue("$step wasn't reached", step in host.steps)
            // the app starts again
            SafeWrite.flush()
            ClipStore.init(dir)
            val r = now()
            assertTrue("$step: the list names sound that is gone", r.segments.all { File(ClipStore.sessionsDir, it.name).isFile })
            pass(host)
            val after = now()
            assertTrue(step, after.obs.single().swapped)
            assertEquals(step, setOf(after.segments.single().name), sounds())
            assertTrue(step, host.synced.getValue("a.mkv").takenIn)
            assertEquals(step, emptyList<String>(), notes())
        }
    }

    @Test fun aClipTrimmedWhileItWorksGoesThroughAsItIsNow() {
        val m = Morning(dir, listOf(0L..59_999L, 100_000L..159_999L), mapOf("a.mkv" to listOf(10_000L..199_999L)))
        val host = Host()
        keep(m.session().copy(clips = listOf(Clip("x", 70_000, 80_000))))
        host.sync("a.mkv", m.copy("a.mkv"))
        host.at = mapOf("checked" to { ClipStore.update("session-1") { r -> r.copy(clips = listOf(Clip("x", 72_000, 75_000, note = "new"), Clip("y", 10_000, 12_000))) } })
        pass(host)
        val c = now().clips.first { it.id == "x" }
        assertEquals("new", c.note)
        assertEquals(112_000.0, c.startMs.toDouble(), 2.0)
        assertEquals(2, now().clips.size)
    }

    @Test fun aRepairedClipKeepsItsSound() {
        val m = simple()
        val host = Host()
        keep(m.session().copy(clips = listOf(Clip("x", 50_000, 60_000, audioSource = "obs", repairedFile = "x-1.m4a", repairedFromMs = 40_000, repairedToMs = 70_000))))
        host.sync("a.mkv", m.copy("a.mkv"))
        pass(host)
        assertEquals("x-1.m4a", now().clips.single().repairedFile)
        assertEquals("obs", now().clips.single().audioSource)
    }

    @Test fun aSessionWhoseSoundIsGoneIsLeftAloneAndSoIsItsCopy() {
        val m = simple()
        val host = Host()
        keep(m.session())
        ClipStore.sessionsDir.listFiles()!!.forEach { it.delete() }
        host.sync("a.mkv", m.copy("a.mkv"))
        pass(host)
        assertNull(state())
        assertFalse(now().obs.single().swapped)
        assertTrue(host.copies.getValue("a.mkv").exists())
    }

    @Test fun theCopyStaysUntilEverySessionWithPartOfItHasIt() {
        val wall = mapOf("a.mkv" to listOf(10_000L..189_999L))
        val one = Morning(dir, listOf(0L..89_999L), wall, name = "session-1")
        val two = Morning(dir, listOf(100_000L..199_999L), wall, name = "session-2")
        val host = Host()
        keep(one.session())
        keep(two.session().copy(live = true))
        host.sync("a.mkv", one.copy("a.mkv"))
        pass(host)
        assertTrue(now("session-1").obs.single().swapped)
        assertEquals(SessionSwap.State.AfterSession, state("session-2"))
        assertFalse(host.synced.getValue("a.mkv").takenIn)
        ClipStore.update("session-2") { it.copy(live = false) }
        pass(host)
        assertTrue(now("session-2").obs.single().swapped)
        assertTrue(host.synced.getValue("a.mkv").takenIn)
        assertEquals(2, sounds().size)
    }

    @Test fun aSoundProjectMovesWithItsSession() {
        val m = Morning(dir, listOf(0L..59_999L, 100_000L..159_999L), mapOf("a.mkv" to listOf(10_000L..199_999L)))
        val host = Host()
        keep(m.session().copy(clips = listOf(Clip("x", 55_000, 65_000))))
        val words = WordBlock("w", "text", "hello", fromMs = 6_000, toMs = 8_000)
        StudioProjects.save(StudioProject("session-1|x|1", StudioProject.SOUND, 55_000, 65_000, parts = listOf(VideoPart("", 55_000, 65_000, 55_000)), words = listOf(words)))
        host.sync("a.mkv", m.copy("a.mkv"))
        pass(host)
        val p = StudioProjects.load("session-1|x|1")!!
        assertEquals(50_000.0, p.parts.single().lengthMs.toDouble(), 2.0)
        assertEquals(46_000.0, p.words.single().fromMs.toDouble(), 2.0)
    }

    @Test fun aHeldNoteThatMatchesItselfAtManyPlacesPassesItsCheck() {
        // a 50 Hz hum: exactly the same every 20 ms
        val piece = File(dir, "s-000.aac")
        Mix.write(piece, 10_000L * 48) { (8_000 * kotlin.math.sin((it % 960) * 2 * Math.PI / 960)).toInt().toShort() }
        val sound = SwapSound(RawCodec(), listOf(piece to AudioSeg(piece.name, 0, 10_000)), emptyMap())
        val plan = SwapPlan.Plan(listOf(SwapPlan.Part(0, 10_000, "", 0)), emptyList(), 10_000, emptyList(), emptyList())
        val out = File(dir, "new.m4a")
        val built = sound.build(plan, out, 0)
        assertNull(sound.check(plan, out, built.envelope!!))
    }

    @Test fun clipsFromAListMadeBeforeGoWhereTheirMomentsAreNow() {
        val m = Morning(dir, listOf(0L..59_999L, 100_000L..159_999L), mapOf("a.mkv" to listOf(10_000L..199_999L)))
        val host = Host()
        keep(m.session())
        val before = now()
        host.sync("a.mkv", m.copy("a.mkv"))
        pass(host)
        ClipStore.importClips(listOf(before.copy(clips = listOf(Clip("old", 80_000, 90_000)))))
        assertEquals(120_000.0, now().clips.single().startMs.toDouble(), 2.0)
    }

    /** a folder where the list is written beside itself: every write of the list fails, as with a full disk */
    private val blocker get() = File(dir, "recordings.json.tmp")
    private fun onStorage() = File(dir, "recordings.json").readText()

    @Test fun whileTheListIsNotOnStorageTheOldPiecesStay() {
        val m = simple()
        val host = Host()
        keep(m.session())
        SafeWrite.flush()
        val old = now().segments.map { it.name }
        host.sync("a.mkv", m.copy("a.mkv"))
        host.at = mapOf("noted" to { SafeWrite.flush(); blocker.mkdirs() })
        pass(host)
        pass(host)
        assertTrue(old.all { File(ClipStore.sessionsDir, it).isFile })
        assertTrue(old.all { it in onStorage() })
        assertFalse(host.synced.getValue("a.mkv").takenIn)
        // room again
        blocker.deleteRecursively()
        pass(host)
        assertEquals(setOf(now().segments.single().name), sounds())
        assertTrue(now().segments.single().name in onStorage())
        assertTrue(host.synced.getValue("a.mkv").takenIn)
        assertEquals(emptyList<String>(), notes())
    }

    @Test fun whileTheListIsNotOnStorageNoOtherSessionIsStarted() {
        val one = Morning(dir, listOf(0L..89_999L), mapOf("a.mkv" to listOf(10_000L..79_999L)), name = "session-1")
        val two = Morning(dir, listOf(100_000L..189_999L), mapOf("b.mkv" to listOf(110_000L..179_999L)), name = "session-2")
        val host = Host()
        keep(one.session())
        keep(two.session())
        SafeWrite.flush()
        host.sync("a.mkv", one.copy("a.mkv"))
        host.sync("b.mkv", two.copy("b.mkv"))
        host.at = mapOf("noted" to { SafeWrite.flush(); blocker.mkdirs() })
        pass(host)
        assertEquals(1, host.steps.count { it == "noted" })
        blocker.deleteRecursively()
        host.at = emptyMap()
        pass(host)
        assertTrue(now("session-1").obs.single().swapped && now("session-2").obs.single().swapped)
        assertEquals(2, sounds().size)
    }

    @Test fun theOldPiecesStayWhileTheNewSoundIsNotThere() {
        val m = simple()
        val host = Host()
        keep(m.session())
        val old = now().segments.map { it.name }
        host.sync("a.mkv", m.copy("a.mkv"))
        host.killAt = "switched"
        runCatching { pass(host) }
        SafeWrite.flush()
        ClipStore.init(dir)
        File(ClipStore.sessionsDir, now().segments.single().name).delete()
        pass(host)
        assertTrue(old.all { File(ClipStore.sessionsDir, it).isFile })
    }

    @Test fun aNewSoundIsNotThrownAwayWhileThePhonesPiecesArentAllThere() {
        val m = simple()
        val host = Host()
        keep(m.session())
        val old = now().segments.map { it.name }
        host.sync("a.mkv", m.copy("a.mkv"))
        host.killAt = "noted"
        runCatching { pass(host) }
        val new = sounds().single { Swapper.isSwapName(it) }
        File(ClipStore.sessionsDir, old.first()).delete()
        host.copies.clear()
        pass(host)
        assertTrue(File(ClipStore.sessionsDir, new).isFile)
    }

    private fun failing(message: () -> Throwable) = object : RawCodec() {
        override fun encoder(out: File, bitRate: Int): dev.sharptalons.obsdirector.audio.SoundOut? {
            val e = super.encoder(out, bitRate)!!
            return if (!out.name.startsWith("session-2")) e else object : dev.sharptalons.obsdirector.audio.SoundOut {
                override fun write(pcm: ShortArray, len: Int): Boolean = throw message()
                override fun finish() = e.finish()
            }
        }
    }

    @Test fun aCrashInOneSessionIsSaidAndTheOthersStillGetTheirs() {
        for (crash in listOf<() -> Throwable>({ IllegalStateException("x") }, { OutOfMemoryError() })) {
            start()
            val one = Morning(dir, listOf(0L..89_999L), mapOf("a.mkv" to listOf(10_000L..79_999L)), name = "session-1")
            val two = Morning(dir, listOf(100_000L..189_999L), mapOf("b.mkv" to listOf(110_000L..179_999L)), name = "session-2")
            val host = Host(failing(crash))
            keep(one.session())
            keep(two.session()) // the newest: tried first
            host.sync("a.mkv", one.copy("a.mkv"))
            host.sync("b.mkv", two.copy("b.mkv"))
            runCatching { pass(host) }
            assertTrue(now("session-1").obs.single().swapped)
            assertFalse(now("session-2").obs.single().swapped)
            assertTrue(state("session-2") is SessionSwap.State.Failed)
            assertTrue(sounds().none { it.endsWith(".part") })
        }
    }

    @Test fun aBuildThatFailedIsNotTriedAgainAfterTheAppStartsAgain() {
        val m = Morning(dir, listOf(0L..89_999L), mapOf("a.mkv" to listOf(10_000L..79_999L)), name = "session-2")
        var builds = 0
        val host = Host(object : RawCodec() {
            override fun encoder(out: File, bitRate: Int): dev.sharptalons.obsdirector.audio.SoundOut? {
                if (out.name.endsWith(".part")) builds++
                return if (out.name.endsWith(".part")) null else super.encoder(out, bitRate)
            }
        })
        keep(m.session())
        host.sync("a.mkv", m.copy("a.mkv"))
        pass(host)
        val said = state("session-2")
        assertTrue(said is SessionSwap.State.Failed)
        // the app starts again
        SessionSwap.state.value = emptyMap()
        pass(host)
        assertEquals(1, builds)
        assertEquals(said, state("session-2"))
        // Try again
        SessionSwap.retry("session-2")
        pass(host)
        assertEquals(2, builds)
        // and something of it changing
        host.synced["a.mkv"] = host.synced.getValue("a.mkv").copy(sha256 = "y")
        pass(host)
        assertEquals(3, builds)
        // or a new version of the app
        host.version = "2"
        pass(host)
        assertEquals(4, builds)
    }

    @Test fun aBeatAtTheEdgeOfATenthOfASecondIsNotTakenForSilence() {
        val piece = File(dir, "s-000.aac")
        Mix.write(piece, 10_000L * 48) { if (it in 52_790L until 52_800L) 20_000 else 30 }
        // a millisecond late, as far as lining up may be out: the beat lands in the next tenth
        val sound = SwapSound(RawCodec(delay = 48), listOf(piece to AudioSeg(piece.name, 0, 10_000)), emptyMap())
        val plan = SwapPlan.Plan(listOf(SwapPlan.Part(0, 10_000, "", 0)), emptyList(), 10_000, emptyList(), emptyList())
        val out = File(dir, "new.m4a")
        val built = sound.build(plan, out, 0)
        assertNull(sound.check(plan, out, built.envelope!!))
    }

    @Test fun aLongWaitForQuietLetsTheNotificationGoAndTakesItAgain() {
        val m = simple()
        val host = Host()
        keep(m.session())
        host.sync("a.mkv", m.copy("a.mkv"))
        var asked = 0
        val during = ArrayList<List<Int?>>()
        // someone starts listening in the middle, for a long while
        host.quiet = {
            if (host.worked.size < 3) true else (++asked > 100).also { if (asked == 100) during += host.worked.toList() }
        }
        pass(host)
        assertNull("still up after minutes of waiting", during.single().last())
        val after = host.worked.drop(during.single().size)
        assertTrue("not taken up again", after.firstOrNull() != null)
        assertTrue(now().obs.single().swapped)
    }

    private fun notes() = dir.list()!!.filter { it.startsWith("swap") && it != "swap-failed.json" }

    @Test fun aThrowAfterTheSwitchIsNotAFailedBuild() {
        val m = simple()
        val host = Host()
        keep(m.session())
        val old = now().segments.map { it.name }
        host.sync("a.mkv", m.copy("a.mkv"))
        var once = true
        host.at = mapOf("switched" to { if (once) { once = false; throw IllegalStateException("x") } })
        pass(host)
        assertNull(state())
        assertFalse(File(dir, "swap-failed.json").exists())
        assertTrue(old.all { File(ClipStore.sessionsDir, it).isFile })
        pass(host)
        assertEquals(setOf(now().segments.single().name), sounds())
        assertEquals(listOf("session-1"), host.cut)
        assertEquals(emptyList<String>(), notes())
    }

    @Test fun aNoteThatKeepsFailingDoesWhatItCanAndHoldsNobodyElseUp() {
        val one = Morning(dir, listOf(0L..89_999L), mapOf("a.mkv" to listOf(10_000L..79_999L)), name = "session-1")
        val two = Morning(dir, listOf(100_000L..189_999L), mapOf("b.mkv" to listOf(110_000L..179_999L)), name = "session-2")
        val host = Host()
        keep(one.session())
        keep(two.session()) // the newest: first
        host.sync("a.mkv", one.copy("a.mkv"))
        host.sync("b.mkv", two.copy("b.mkv"))
        var failures = 0
        host.following = { if (it.file == "session-2") { failures++; throw IllegalStateException("x") } }
        pass(host)
        pass(host)
        assertTrue(now("session-1").obs.single().swapped)
        assertEquals(1, notes().size)
        assertNull(state("session-2"))
        assertTrue("session-2" in host.cut) // the other parts are done all the same
        repeat(10) { pass(host) }
        assertEquals(Swapper.MOST_FINISHES, failures)
        assertEquals(emptyList<String>(), notes())
        assertEquals(2, sounds().size)
    }

    private fun dropped(): Pair<Host, StudioProject> {
        val m = Morning(dir, listOf(0L..59_999L, 100_000L..159_999L), mapOf("a.mkv" to listOf(10_000L..199_999L)))
        val host = Host()
        keep(m.session().copy(clips = listOf(Clip("x", 80_000, 90_000))))
        val p = StudioProject("session-1|x|1", StudioProject.SOUND, 80_000, 90_000, parts = listOf(VideoPart("", 80_000, 90_000, 80_000)))
        StudioProjects.save(p)
        host.sync("a.mkv", m.copy("a.mkv"))
        return host to p
    }

    @Test fun aProjectEditedBeforeTheNoteIsFinishedKeepsTheEditAndMovesOnce() {
        for (step in listOf("switched", "followed")) {
            start()
            val (host, p) = dropped()
            host.killAt = step
            runCatching { pass(host) }
            SafeWrite.flush()
            val word = WordBlock("w", "text", "mine", fromMs = 1_000, toMs = 2_000)
            StudioProjects.change(p.key) { copy(words = listOf(word)) }
            pass(host)
            val after = StudioProjects.load(p.key)!!
            assertEquals(step, listOf(word), after.words)
            assertEquals(step, 120_000.0, after.clipStart.toDouble(), 2.0)
            assertEquals(step, 120_000.0, after.parts.single().fromMs.toDouble(), 2.0)
        }
    }

    @Test fun aClipWhereTheSessionHasNoSoundTakesItFromTheCopyFirst() {
        val wall = mapOf("a.mkv" to listOf(10_000L..199_999L))
        val one = Morning(dir, listOf(0L..89_999L), wall, name = "session-1")
        val two = Morning(dir, listOf(100_000L..219_999L), wall, name = "session-2")
        val host = Host()
        host.takes = false
        keep(one.session())
        // its second minute, where the recording was, is gone; the clip is there
        keep(two.session().let { r -> r.copy(obs = r.obs.map { it.copy(fromMs = 60_000, toMs = 100_000, fileStartMs = it.fileStartMs + 60_000) },
            clips = listOf(Clip("gone", 70_000, 80_000))) })
        File(ClipStore.sessionsDir, "session-2-001.aac").delete()
        host.sync("a.mkv", one.copy("a.mkv"))
        pass(host)
        assertTrue(now("session-1").obs.single().swapped)
        assertEquals(listOf("gone"), host.asked)
        assertFalse(host.synced.getValue("a.mkv").takenIn)
    }
}
