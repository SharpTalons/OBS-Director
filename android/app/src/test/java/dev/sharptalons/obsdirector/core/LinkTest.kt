package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.net.Connection
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** How the phone reaches the PC, against a made-up one here: OBS on 4466, the PC app on 4476. */
class LinkTest {
    private class FakePc(val port: Int, ip: String = "127.0.0.1", private val refuse: String? = null) {
        private val server = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(ip, port)) }
        private val sockets = CopyOnWriteArrayList<Socket>()
        @Volatile var hellos = 0

        init {
            thread(isDaemon = true) {
                while (true) {
                    val s = runCatching { server.accept() }.getOrNull() ?: break
                    sockets += s
                    thread(isDaemon = true) {
                        runCatching {
                            val input = s.getInputStream().bufferedReader()
                            input.readLine()
                            hellos++
                            val say = if (refuse != null) """{"type":"error","code":"$refuse","message":"Not this phone."}"""
                                else """{"type":"welcome","pc":"BOOTH-PC","port":$port}"""
                            s.getOutputStream().write((say + "\n").toByteArray())
                            while (input.readLine() != null) Unit
                        }
                    }
                }
            }
        }

        /** as a program closing does */
        fun close() { server.close(); sockets.forEach { runCatching { it.close() } } }
    }

    private val welcomes = LinkedBlockingQueue<String>()
    private val refusals = LinkedBlockingQueue<Pair<String, String>>()
    @Volatile private var retries = 0
    @Volatile private var lost = 0
    private val pcs = ArrayList<FakePc>()
    private var link: Connection? = null

    private fun pc(p: FakePc) = p.also { pcs += it }

    private fun connect(keepTrying: Boolean, host: String = "127.0.0.1") = Connection(host, 4466, "made-up-id", "Booth phone", object : Connection.Listener {
        override fun onWelcome(info: JsonObject) { welcomes.put(info["port"].toString()) }
        override fun onMessage(msg: JsonObject) {}
        override fun onLost(reason: String) { lost++; assertTrue(reason, Connection.closedByPc(reason)) }
        override fun onRejected(message: String, code: String) { refusals.put(message to code) }
        override fun onPending(message: String) {}
        override fun onRetry(attempt: Int) { retries = attempt }
    }, keepTrying = keepTrying).also { link = it; it.start() }

    private fun welcome(seconds: Long) = welcomes.poll(seconds, TimeUnit.SECONDS)

    @After fun leave() { link?.close(); pcs.forEach { it.close() } }

    @Test fun `a known PC is waited for until the PC app answers, 25 s on`() {
        connect(keepTrying = true)
        assertEquals(null, refusals.poll(25, TimeUnit.SECONDS))
        assertTrue("$retries", retries >= 6)
        pc(FakePc(4476))
        assertEquals("4476", welcome(15))
    }

    @Test fun `a PC never connected to is given up on, and the words name both programs`() {
        connect(keepTrying = false)
        val (message, code) = refusals.poll(15, TimeUnit.SECONDS)!!
        assertEquals("unreachable", code)
        assertTrue(message, "OBS Director app" in message)
    }

    @Test fun `a connection the PC closed goes to the other port at once, and back`() {
        val obs = pc(FakePc(4466))
        val app = pc(FakePc(4476))
        connect(keepTrying = true)
        assertEquals("4466", welcome(5))
        obs.close()
        val t = System.nanoTime()
        assertEquals("4476", welcome(5))
        assertTrue("waited ${(System.nanoTime() - t) / 1_000_000} ms", System.nanoTime() - t < 1_500_000_000)
        pc(FakePc(4466))
        app.close()
        assertEquals("4466", welcome(5))
        assertEquals(2, lost)
    }

    @Test fun `a refusal ends it, for a known PC too`() {
        val obs = pc(FakePc(4466, refuse = "denied"))
        connect(keepTrying = true)
        assertEquals("denied", refusals.poll(5, TimeUnit.SECONDS)!!.second)
        Thread.sleep(3000)
        assertEquals(1, obs.hellos)
    }

    @Test fun `a PC that moved is tried at its new address`() {
        pc(FakePc(4466, ip = "127.0.0.2"))
        val c = connect(keepTrying = true, host = "127.0.0.3")
        assertEquals(null, welcome(3))
        c.moveTo("127.0.0.2")
        assertEquals("4466", welcome(15))
        assertEquals("127.0.0.2", c.peerHost)
    }

    // -------------------------------------------------------------- the choices

    private val known = Settings(lastIp = "192.0.2.5", lastPcKnown = true)

    @Test fun `the app connects by itself only to a known PC nobody turned away from`() {
        assertTrue(connectsByItself(known, again = false, refused = false))
        assertFalse(connectsByItself(known, again = false, refused = true))
        assertFalse(connectsByItself(known.copy(disconnectedByChoice = true), again = true, refused = false))
        assertFalse(connectsByItself(known.copy(lastPcKnown = false), again = false, refused = false))
        assertFalse(connectsByItself(known.copy(connectOnOpen = false), again = false, refused = false))
        // what was being looked for when the app left is looked for again, switch or not
        assertTrue(connectsByItself(known.copy(connectOnOpen = false), again = true, refused = false))
    }

    @Test fun `the last PC is told by its id, else its address`() {
        val s = known.copy(lastPcId = "made-up-1")
        assertTrue(isLastPc(s, "made-up-1", "192.0.2.9"))
        assertFalse(isLastPc(s, "made-up-2", "192.0.2.5"))
        assertTrue(isLastPc(s, "", "192.0.2.5"))
        assertFalse(isLastPc(s, "", "192.0.2.9"))
    }

    @Test fun `the alarm waits only for an orderly close with nothing at stake`() {
        assertTrue(alarmCanWait(orderly = true, autoReconnect = true, clipRunning = false, recording = false))
        assertFalse(alarmCanWait(orderly = false, autoReconnect = true, clipRunning = false, recording = false))
        assertFalse(alarmCanWait(orderly = true, autoReconnect = false, clipRunning = false, recording = false))
        assertFalse(alarmCanWait(orderly = true, autoReconnect = true, clipRunning = true, recording = false))
        assertFalse(alarmCanWait(orderly = true, autoReconnect = true, clipRunning = false, recording = true))
    }
}
