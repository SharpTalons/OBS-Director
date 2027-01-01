package dev.sharptalons.obsdirector.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The order of the PC's videos, as the person changes it from the phone. */
class PcOrderTest {
    private val real = Booth.send
    // (Booth lives on between tests: nothing of this one is left in it)
    @After fun back() { Booth.send = real; Booth.onLost() }

    private fun job(id: String, state: String = "waiting", created: Long = 1, order: Int? = null) =
        VideoJob(id, "a.mkv", id, 1, "t", "Ama", "", state, 0.0, "", "", created, order = order)

    @Test fun `what can be moved, in the PC's order`() {
        val jobs = listOf(job("c", created = 3), job("a", created = 1), job("made", "cutting"), job("b", "paused", 2), job("first", created = 9, order = 0),
            job("done", "done"), job("asked:x"))
        assertEquals(listOf("first", "a", "b", "c"), QueueOrder.waiting(jobs))
    }

    @Test fun `moving, and a list that arrived meanwhile`() {
        val ids = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), QueueOrder.move(ids, "a", "c", below = true))
        assertEquals(listOf("d", "a", "b", "c"), QueueOrder.move(ids, "d", "a", below = false))
        // asked twice before the screen has caught up: no swapping back
        assertEquals(QueueOrder.move(ids, "a", "b", true), QueueOrder.move(QueueOrder.move(ids, "a", "b", true), "a", "b", true))
        assertEquals(ids, QueueOrder.move(ids, "a", "gone", true))
        assertEquals(listOf("c", "a", "new"), QueueOrder.merge(listOf("c", "b", "a"), listOf("a", "c", "new")))
    }

    @Test fun `in the numbered list the place isn't said twice`() {
        assertEquals("" to "", WorkQueue.inList("In the queue · next") to WorkQueue.inList("In the queue · 3rd"))
        assertEquals("In the queue · paused", WorkQueue.inList("In the queue · paused"))
        assertEquals("In the queue · waiting for space", WorkQueue.inList("In the queue · waiting for space"))
    }

    @Test fun `who may move them`() {
        assertEquals(true to null, QueueOrder.may(true, true, true))
        assertEquals(false to "Only the controller can change this order", QueueOrder.may(true, true, false))
        assertEquals(false to "Update OBS Director on the PC to change this order", QueueOrder.may(true, false, true))
        assertEquals(false to null, QueueOrder.may(false, true, true))
    }

    // a stand-in for the PC: each send waits to be answered
    private var pc = listOf("a", "b", "c")
    private val sent = ArrayList<List<String>>()
    private var answer = CompletableDeferred<String?>()
    private val said = ArrayList<String>()
    private var undo: (() -> Unit)? = null
    private val order = Reorder(CoroutineScope(Dispatchers.Unconfined), { pc }, { ids -> sent += ids; answer.await().also { answer = CompletableDeferred() } },
        { words, back -> said += words; undo = back })
    private fun answers(wrong: String? = null) { if (wrong == null) pc = sent.last(); answer.complete(wrong) }

    @Test fun `the row stays where it was put, then the PC's word is shown, with Undo`() {
        order.move("c", "a", below = false)
        assertEquals(listOf(listOf("c", "a", "b")), sent)
        assertEquals(listOf("c", "a", "b"), order.shown(pc))
        answers()
        assertNull(order.held.value.ids)
        assertEquals(listOf("Order changed"), said)
        undo!!()
        assertEquals(listOf("a", "b", "c"), sent.last())
        answers()
        // an Undo offers no Undo of itself
        assertEquals(1, said.size)
    }

    @Test fun `refused, back to the PC's order with a plain sentence`() {
        order.move("c", "a", below = false)
        answers("The PC is busy. Try the order again.")
        assertEquals(pc, order.shown(pc))
        assertEquals(listOf("The PC is busy. Try the order again."), said)
        assertNull(undo)
    }

    @Test fun `while a finger drags, lists arriving wait, and at the drop what came is kept in`() {
        order.grab()
        order.drag("c", "a", false)
        pc = listOf("a", "b", "c", "d")
        assertEquals(listOf("c", "a", "b"), order.shown(pc))
        order.drop()
        assertEquals(listOf("c", "a", "b", "d"), sent.single())
    }

    @Test fun `two quick moves, the last one wins`() {
        order.move("c", "a", false)
        order.move("b", "c", false)
        order.move("a", "b", false)
        // one at a time: the one on its way, then only the newest
        assertEquals(1, sent.size)
        answers("refused")
        assertEquals(listOf(listOf("c", "a", "b"), listOf("a", "b", "c")), sent)
        assertEquals(listOf("a", "b", "c"), order.shown(listOf("c", "a", "b")))
        answers()
        // the superseded refusal is not said
        assertEquals(listOf("Order changed"), said)
    }

    @Test fun `let go where it was, or broken off, nothing is sent`() {
        order.grab(); order.drop()
        order.grab(); order.drag("c", "a", false); order.cancel()
        assertTrue(sent.isEmpty())
        assertNull(order.held.value.ids)
    }

    @Test fun `when nothing is left to order at the drop, nothing is sent and nothing said`() {
        for (left in listOf(emptyList(), listOf("c"))) {
            pc = listOf("a", "b", "c")
            order.grab()
            order.drag("c", "a", false)
            pc = left
            order.drop()
            assertTrue(sent.isEmpty())
            assertTrue(said.isEmpty())
            assertNull(order.held.value.ids)
        }
    }

    @Test fun `Undo tapped during a drag doesn't break the drag`() {
        order.move("c", "a", below = false)
        answers()
        order.grab()
        order.drag("b", "c", below = false)
        undo!!()
        assertTrue(order.held.value.dragging)
        assertEquals(listOf("b", "c", "a"), order.held.value.ids)
        assertTrue(order.drag("a", "b", below = false))
        order.drop()
        answers()
        answers()
        assertEquals("the drag's is the last word", listOf("a", "b", "c"), sent.last())
        assertNull(order.held.value.ids)
    }

    @Test fun `the PC is told the whole list, and its answer is taken`() = runBlocking {
        val asked = ArrayList<Pair<String, Map<String, JsonElement>>>()
        var reply: String? = """{"ok":true,"data":{"jobs":[{"id":"b","file":"a.mkv","clipId":"b","state":"waiting","order":0}]}}"""
        Booth.send = { cmd, args -> asked += cmd to args; reply?.let { Json.parseToJsonElement(if (cmd == "video.list") """{"ok":false}""" else it).jsonObject } }
        assertNull(Booth.setOrder(listOf("b", "a")))
        assertEquals("video.order", asked.single().first)
        assertEquals(listOf("b", "a"), asked.single().second.getValue("ids").jsonArray.map { it.jsonPrimitive.content })
        assertEquals("b", Booth.jobs.value.single().id)
        for ((code, words) in listOf("busy" to "The PC is busy. Try the order again.", "not_controller" to "Only the device that controls OBS can do that.",
            "no_controller" to "Choose a controller in OBS first (Tools › OBS Director › Devices).", "bad_order" to "The PC didn't take that order. Try again.",
            "write_failed" to "The PC couldn't save the order. Check its disk.", "timeout" to "No answer from the PC. Try again.")) {
            reply = """{"ok":false,"error":"$code"}"""
            assertEquals(words, Booth.setOrder(listOf("b")))
        }
        reply = null
        assertEquals("Connect to the PC first.", Booth.setOrder(listOf("b")))
    }

    @Test fun `only a PC that says it can is offered the order`() {
        fun welcome(s: String) = Booth.onWelcome(Json.parseToJsonElement(s) as JsonObject)
        welcome("""{"cutter":true,"videoOrder":true}""")
        assertTrue(Booth.canOrder.value)
        welcome("""{"cutter":true}""")
        assertTrue(!Booth.canOrder.value)
        Booth.onLost()
    }
}
