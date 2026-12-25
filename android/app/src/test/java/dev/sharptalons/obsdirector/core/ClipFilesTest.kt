package dev.sharptalons.obsdirector.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ClipFilesTest {
    // built anew each time, as officialView() builds them: createdAt differs
    private var made = 0L
    private fun clip(id: String) = Clip(id, 0, 10_000, createdAt = ++made)
    private val mine get() = listOf(clip("mine"))
    private val theirs get() = clip("theirs")

    private class Pc(var booth: (List<Clip>) -> BoothAnswer) : ListPc {
        val writes = ArrayList<List<String>>()
        /** set: the next write waits for it */
        var hold: CompletableDeferred<Unit>? = null
        var up = true
        var picture = 1
        var onWrite: () -> Unit = {}
        override fun stamp(file: String): Any? = picture
        override fun linked() = up
        override suspend fun sync(file: String, clips: List<Clip>) = booth(clips)
        override suspend fun write(file: String, view: List<Clip>): String? {
            hold?.let { h -> hold = null; h.await() }
            onWrite()
            writes += view.map { it.id }
            return null
        }
    }

    private val had = HashSet<String>()
    private fun files(pc: Pc) = ClipFiles(pc, { it in had }, { f, any -> if (any) had += f else had -= f })
    private suspend fun settle() = repeat(20) { yield() }

    @Test fun `a booth list that can't be got writes nothing`() = runBlocking<Unit> {
        val pc = Pc { BoothAnswer.Failed("timeout") }
        assertEquals(ListSent("timeout", booth = true), files(pc).send("f") { mine })
        assertEquals(emptyList<List<String>>(), pc.writes)
    }

    @Test fun `an older PC without a booth list gets the plain way`() = runBlocking<Unit> {
        val pc = Pc { BoothAnswer.NoBooth }
        assertEquals(ListSent(null), files(pc).send("f") { mine })
        assertEquals(listOf(listOf("mine")), pc.writes)
    }

    @Test fun `what list_sync answered`() {
        fun answer(s: String?) = boothAnswer(s?.let { Json.parseToJsonElement(it).jsonObject }) { mine }
        assertEquals("mine", (answer("""{"ok":true,"data":{}}""") as BoothAnswer.Official).clips.single().id)
        assertEquals(BoothAnswer.Failed("write_failed"), answer("""{"ok":false,"error":"write_failed"}"""))
        assertEquals(BoothAnswer.Failed("timeout"), answer("""{"ok":false,"error":"timeout"}"""))
        assertEquals(BoothAnswer.Failed("not_connected"), answer(null))
        assertEquals(BoothAnswer.Failed("failed"), answer("""{"ok":true}"""))
        assertEquals(BoothAnswer.Failed("unknown_command"), answer("""{"ok":false,"error":"unknown_command"}"""))
    }

    @Test fun `the last official clip put aside empties the files`() = runBlocking<Unit> {
        val pc = Pc { BoothAnswer.Official(listOf(theirs)) }
        val f = files(pc)
        f.official("f") { listOf(theirs) }
        f.official("f") { emptyList() }
        assertEquals(listOf(listOf("theirs"), emptyList()), pc.writes)
        // once
        f.official("f") { emptyList() }
        assertEquals(2, pc.writes.size)
    }

    @Test fun `also after a restart, but not where no list was written`() = runBlocking<Unit> {
        val pc = Pc { BoothAnswer.NoBooth }
        files(pc).official("f") { emptyList() }
        assertEquals(0, pc.writes.size)
        had += "f"
        files(pc).official("f") { emptyList() }
        assertEquals(listOf(emptyList<String>()), pc.writes)
    }

    @Test fun `a change made while a send is under way is sent after it`() = runBlocking<Unit> {
        val pc = Pc { BoothAnswer.NoBooth }
        val f = files(pc)
        var now = mine
        val gate = CompletableDeferred<Unit>()
        pc.hold = gate
        launch { f.send("f") { now } }
        settle()
        now = mine + clip("new")
        launch { f.send("f") { now } }
        settle()
        gate.complete(Unit)
        settle()
        assertEquals(listOf(listOf("mine"), listOf("mine", "new")), pc.writes)
    }

    @Test fun `the booth's change waits for a send under way, and the newest is written last`() = runBlocking<Unit> {
        val pc = Pc { BoothAnswer.Official(it) }
        val f = files(pc)
        val gate = CompletableDeferred<Unit>()
        pc.hold = gate
        launch { f.send("f") { mine } }
        settle()
        var official = mine
        launch { f.official("f") { official } }
        settle()
        official = mine + theirs
        gate.complete(Unit)
        settle()
        assertEquals(listOf(listOf("mine"), listOf("mine", "theirs")), pc.writes)
    }

    @Test fun `another recording doesn't wait`() = runBlocking<Unit> {
        val pc = Pc { BoothAnswer.NoBooth }
        val f = files(pc)
        val gate = CompletableDeferred<Unit>()
        pc.hold = gate
        launch { f.send("a") { mine } }
        settle()
        f.send("b") { listOf(clip("b")) }
        assertEquals(listOf(listOf("b")), pc.writes)
        gate.complete(Unit)
    }

    @Test fun `the same list built again isn't written again`() = runBlocking<Unit> {
        val pc = Pc { BoothAnswer.Official(listOf(theirs)) }
        val f = files(pc)
        f.send("f") { mine }
        f.official("f") { listOf(theirs) }
        f.official("f") { listOf(theirs) }
        assertEquals(1, pc.writes.size)
        f.official("f") { listOf(theirs.copy(note = "Sermon")) }
        assertEquals(2, pc.writes.size)
    }

    @Test fun `a picture that changes during a write is written again`() = runBlocking<Unit> {
        for (bySend in listOf(true, false)) {
            val pc = Pc { BoothAnswer.Official(listOf(theirs)) }
            val f = files(pc)
            pc.onWrite = { pc.picture = 2; pc.onWrite = {} }
            if (bySend) f.send("f") { mine } else f.official("f") { listOf(theirs) }
            f.official("f") { listOf(theirs) }
            assertEquals(2, pc.writes.size)
        }
    }

    @Test fun `a link lost during a send writes nothing`() = runBlocking<Unit> {
        lateinit var pc: Pc
        pc = Pc { pc.up = false; BoothAnswer.NoBooth }
        assertEquals(ListSent("disconnected", booth = true), files(pc).send("f") { mine })
        assertEquals(emptyList<List<String>>(), pc.writes)
    }

    @Test fun `no booth only for a PC whose welcome says so`() = runBlocking<Unit> {
        fun welcome(s: String) = Booth.onWelcome(Json.parseToJsonElement(s).jsonObject)
        welcome("""{"type":"welcome"}""")
        assertEquals(BoothAnswer.NoBooth, Booth.sync("f", emptyList()))
        // lost, and not yet welcomed again: that says nothing about the PC
        Booth.onLost()
        assertEquals(BoothAnswer.Failed("disconnected"), Booth.sync("f", emptyList()))
    }

    @Test fun `the lists written are remembered, also when many are set at once`() {
        val dir = java.nio.file.Files.createTempDirectory("written").toFile()
        val store = java.io.File(dir, "written-lists.json")
        val w = WrittenLists { store }
        (1..40).map { i -> kotlin.concurrent.thread { w.set("f$i", true) } }.forEach { it.join() }
        w.set("f1", false)
        val again = WrittenLists { store }
        assertEquals((2..40).toList(), (1..40).filter { "f$it" in again })
        assertEquals(listOf("written-lists.json"), dir.list()!!.toList())
        dir.deleteRecursively()
    }

    @Test fun `where a clip begins`() {
        val rec = Recording("s", 0, session = true, obs = listOf(ObsSpan("a.mkv", 0, 100_000, 5_000)), clips = listOf(Clip("c", 20_000, 30_000)))
        val listed = BoothClip("b", 1, 70_000, 80_000, emptyList(), "", emptyList(), "", "", "official", "", false, "")
        assertEquals(25_000L, clipStartIn(listOf(rec), listOf(listed), "a.mkv", "c"))
        assertEquals(70_000L, clipStartIn(listOf(rec), listOf(listed), "a.mkv", "b"))
        assertEquals(null, clipStartIn(listOf(rec), null, "a.mkv", "x"))
    }
}
