package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.net.Connection
import dev.sharptalons.obsdirector.net.data
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** A PC on a real socket, answering video.list and sending video.jobs, and a phone on the app's own [Connection]. */
class FailedVideosPcTest {
    private class Pc {
        private val server = ServerSocket(0)
        val port = server.localPort
        @Volatile var jobs = emptyList<String>()
        @Volatile private var client: Socket? = null

        init {
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val s = runCatching { server.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) {
                        runCatching {
                            val input = s.getInputStream().bufferedReader()
                            input.readLine() // hello
                            client = s
                            send("""{"type":"welcome"}""")
                            while (true) {
                                val msg = Json.parseToJsonElement(input.readLine() ?: break).jsonObject
                                if (msg["cmd"]?.jsonPrimitive?.content == "video.list")
                                    send("""{"type":"result","id":${msg["id"]!!.jsonPrimitive.int},"ok":true,"data":{"jobs":${list()}}}""")
                            }
                        }
                    }
                }
            }
        }

        private fun list() = jobs.joinToString(",", "[", "]")
        @Synchronized private fun send(line: String) { client!!.getOutputStream().apply { write((line + "\n").toByteArray()); flush() } }
        /** the PC's list changed: said to whoever is connected */
        fun now(vararg changed: String) {
            jobs = changed.toList()
            if (client?.isClosed == false) send("""{"type":"video.jobs","jobs":${list()}}""")
        }
        fun drop() { client?.close() }
        fun close() { drop(); server.close() }
    }

    /** What the app does with the list, and nothing more: [saved] is what outlives it. */
    private class Phone(pc: Pc, saved: Map<String, String>?, val controller: Boolean) {
        val failed = FailedVideos(saved)
        private val looks = LinkedBlockingQueue<FailedLook>()
        private lateinit var link: Connection

        init {
            link = Connection("127.0.0.1", pc.port, "id", "Me", object : Connection.Listener {
                override fun onWelcome(info: JsonObject) { thread { runBlocking { take(link.command("video.list").data()!!) } } }
                override fun onMessage(msg: JsonObject) { if (msg["type"]?.jsonPrimitive?.content == "video.jobs") take(msg) }
                override fun onLost(reason: String) {}
                override fun onRejected(message: String, code: String) {}
                override fun onPending(message: String) {}
                override fun onRetry(attempt: Int) {}
            })
            link.start()
        }

        private fun take(d: JsonObject) { looks.put(failed.look(Booth.parseJobs(d["jobs"]!!), "Me", controller)) }
        /** the next look at a list; null if none comes */
        fun look(): FailedLook = looks.poll(10, TimeUnit.SECONDS)!!
        fun said(): List<String>? = look().say?.jobs?.map { it.id }
        fun close() = link.close()
    }

    private fun job(id: String, state: String = "failed", by: String = "Me") =
        """{"id":"$id","file":"service.mkv","clipId":"c$id","n":1,"by":"$by","state":"$state","created":1}"""

    private val pc = Pc()
    private val phones = ArrayList<Phone>()
    private fun phone(saved: Map<String, String>? = emptyMap(), controller: Boolean = false) = Phone(pc, saved, controller).also { phones += it }
    @After fun end() { phones.forEach { it.close() }; pc.close() }

    @Test fun `fails while connected`() {
        pc.jobs = listOf(job("1", "cutting"))
        val p = phone()
        assertNull(p.said())
        pc.now(job("1"))
        assertEquals(listOf("1"), p.said())
        pc.now(job("1"))
        assertNull(p.said())
    }

    @Test fun `fails while away, told on reconnecting`() {
        pc.jobs = listOf(job("1", "cutting"))
        val p = phone()
        assertNull(p.said())
        pc.jobs = listOf(job("1"))
        pc.drop()
        assertEquals(listOf("1"), p.said())
        // and not again after the app restarts
        p.close()
        assertNull(phone(p.failed.known).said())
    }

    @Test fun `fails twice`() {
        pc.jobs = listOf(job("1", "cutting"))
        val p = phone()
        p.look()
        pc.now(job("1"))
        val first = p.look().say!!
        pc.now(job("1", "waiting"))
        assertEquals(setOf(first.tag), p.look().takeAway)
        pc.now(job("1"))
        assertEquals(listOf("1"), p.said())
    }

    @Test fun `five at once`() {
        val p = phone()
        p.look()
        pc.now(*(1..5).map { job("$it") }.toTypedArray())
        assertEquals(listOf("1", "2", "3", "4", "5"), p.said())
    }

    @Test fun `old failures at first start`() {
        pc.jobs = listOf(job("1"), job("2", "missing"))
        val p = phone(saved = null)
        assertNull(p.said())
        pc.now(job("1"), job("2", "missing"), job("3"))
        assertEquals(listOf("3"), p.said())
    }

    @Test fun `someone else's video, as listener`() {
        val p = phone()
        p.look()
        pc.now(job("1", by = "Ann"))
        assertNull(p.said())
    }

    @Test fun cancelled() {
        pc.jobs = listOf(job("1", "cutting"))
        val p = phone(controller = true)
        p.look()
        pc.now(job("1", "cancelled"))
        assertNull(p.said())
    }
}
