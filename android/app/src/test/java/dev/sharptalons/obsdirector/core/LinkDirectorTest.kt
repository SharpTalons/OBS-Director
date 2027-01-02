package dev.sharptalons.obsdirector.core

import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * A made-up PC on this computer: the control channel as OBS (4466) or the PC app (4476) would answer it.
 * [refuse] is an error code it answers hello with.
 */
private class FakePc(port: Int, ip: String = "127.0.0.1", private val closed: Boolean = port == 4476,
                     private val refuse: String? = null, @Volatile var recording: Boolean = false) : AutoCloseable {
    private val server = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(ip, port)) }
    private val sockets = CopyOnWriteArrayList<Socket>()
    @Volatile var hellos = 0

    init {
        thread(isDaemon = true) {
            while (true) {
                val s = runCatching { server.accept() }.getOrNull() ?: break
                sockets += s
                thread(isDaemon = true) { runCatching { serve(s) } }
            }
        }
    }

    private fun serve(s: Socket) {
        val input = s.getInputStream().bufferedReader()
        fun say(line: String) = synchronized(s) { s.getOutputStream().write((line + "\n").toByteArray()) }
        input.readLine() ?: return
        hellos++
        if (refuse != null) { say("""{"type":"error","code":"$refuse","message":"Not this phone."}"""); return }
        say("""{"type":"welcome","proto":2,"pc":"BOOTH-PC","obs":"","plugin":"0.0.0","obsClosed":$closed}""")
        thread(isDaemon = true) {
            runCatching { while (!s.isClosed) { say("""{"type":"status","rec":{"active":$recording},"stream":{"active":false}}"""); Thread.sleep(500) } }
        }
        while (true) {
            val line = input.readLine() ?: return
            val id = Regex("\"id\":(\\d+)").find(line)?.groupValues?.get(1) ?: continue
            say("""{"type":"result","id":$id,"ok":true,"data":{}}""")
        }
    }

    /** as a program closing does: nothing listens any more and every connection is ended */
    override fun close() {
        server.close()
        sockets.forEach { runCatching { it.close() } }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class LinkDirectorTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val pcs = mutableListOf<FakePc>()
    private fun pc(p: FakePc) = p.also { pcs += it }

    private companion object { var started = false }

    @Before fun fresh() {
        Prefs.init(context)
        ClipStore.init(context)
        if (!started) { Director.init(context); started = true }
        Director.disconnect()
        Director.cancelPin()
        Prefs.update { it.copy(lastIp = "127.0.0.1", lastPort = 4466, lastPcName = "BOOTH-PC", lastPcKnown = true,
            disconnectedByChoice = false, connectOnOpen = true, autoListen = true) }
    }

    @After fun leave() {
        Director.disconnect()
        pcs.forEach { it.close() }
        pcs.clear()
        SafeWrite.flush()
    }

    private fun until(seconds: Int, what: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!what()) {
            assertTrue("not within $seconds s: link ${Director.link.value}, error ${Director.error.value}", System.currentTimeMillis() < end)
            Thread.sleep(20)
        }
    }

    /** [what] stays so for the whole time */
    private fun stays(seconds: Int, what: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (System.currentTimeMillis() < end) { assertTrue("link ${Director.link.value}", what()); Thread.sleep(20) }
    }

    private fun lostAlarm() = Director.alerts.value.any { it.id == "net" }
    private fun connected(closed: Boolean) = Director.link.value == LinkState.CONNECTED && Director.obsClosed.value == closed
    private fun listeningAgainNotes() = Director.desk.value.count { "Listening again" in it.text }

    @Test fun `a known PC is looked for quietly until the PC app answers`() {
        Director.appFront()
        until(8) { Director.looking.value }
        stays(25) { Director.link.value == LinkState.CONNECTING && Director.error.value == null && Director.looking.value }
        pc(FakePc(4476))
        until(25) { connected(closed = true) }
        assertFalse(Director.looking.value)
    }

    @Test fun `a PC never connected to is given up on as before`() {
        Director.connect(FoundPc("PC at 127.0.0.1", "127.0.0.1", 4466, lastSeen = 0))
        Prefs.update { it.copy(lastPcKnown = false) }
        Director.connect(FoundPc("PC at 127.0.0.9", "127.0.0.9", 4466, lastSeen = 0))
        until(12) { Director.link.value == LinkState.DISCONNECTED && Director.error.value != null }
        assertTrue(Director.error.value!!, "OBS Director app" in Director.error.value!!)
        assertFalse(Director.looking.value)
        assertFalse(Prefs.settings.value.lastPcKnown)
    }

    @Test fun `OBS closing changes over to the PC app with no alarm, and back again`() {
        val obs = pc(FakePc(4466))
        Director.appFront()
        until(8) { connected(closed = false) }
        assertTrue(Director.listening.value)
        val notes = listeningAgainNotes()
        obs.close()
        stays(5) { !lostAlarm() }
        val app = pc(FakePc(4476))
        until(8) { connected(closed = true) }
        stays(9) { !lostAlarm() } // past the 12 s too
        assertEquals(notes, listeningAgainNotes())

        pc(FakePc(4466))
        app.close()
        until(8) { connected(closed = false) }
        assertFalse(lostAlarm())
        assertTrue(Director.listening.value)
        assertEquals(notes + 1, listeningAgainNotes())
    }

    @Test fun `OBS closing with nothing answering is a lost connection after 12 s`() {
        val obs = pc(FakePc(4466))
        Director.appFront()
        until(8) { connected(closed = false) }
        obs.close()
        stays(10) { !lostAlarm() }
        until(5) { lostAlarm() }
        assertEquals(LinkState.LOST, Director.link.value)
    }

    @Test fun `a connection closed while OBS records alarms at once, and the alarm goes when someone answers`() {
        val obs = pc(FakePc(4466, recording = true))
        Director.appFront()
        until(8) { connected(closed = false) && Director.status.value.recActive }
        obs.close()
        until(2) { lostAlarm() }
        pc(FakePc(4476))
        until(8) { connected(closed = true) }
        assertFalse(lostAlarm())
    }

    @Test fun `a disconnect the person chose is kept over a restart`() {
        val obs = pc(FakePc(4466))
        Director.appFront()
        until(8) { connected(closed = false) }
        Director.disconnect()
        Prefs.init(context) // as after a restart
        Director.appFront()
        stays(2) { Director.link.value == LinkState.DISCONNECTED }
        assertEquals(1, obs.hellos)
        // until they connect again
        Director.connectLast()
        until(8) { connected(closed = false) }
        assertFalse(Prefs.settings.value.disconnectedByChoice)
    }

    @Test fun `the switch keeps the app from connecting by itself`() {
        val obs = pc(FakePc(4466))
        Prefs.update { it.copy(connectOnOpen = false) }
        Director.appFront()
        stays(2) { Director.link.value == LinkState.DISCONNECTED }
        assertEquals(0, obs.hellos)
    }

    @Test fun `looking stops when the app leaves the front and starts again there`() {
        Director.appFront()
        until(8) { Director.looking.value }
        Director.appBack()
        assertEquals(LinkState.DISCONNECTED, Director.link.value)
        assertFalse(Director.looking.value)
        assertFalse(Prefs.settings.value.disconnectedByChoice)
        val obs = pc(FakePc(4466))
        stays(3) { Director.link.value == LinkState.DISCONNECTED }
        assertEquals(0, obs.hellos)
        Director.appFront()
        until(8) { connected(closed = false) }
        // a connection that is up is left alone
        Director.appBack()
        Director.appFront()
        assertEquals(LinkState.CONNECTED, Director.link.value)
        assertEquals(1, obs.hellos)
    }

    @Test fun `a refusal ends it, and is not tried again by itself`() {
        val obs = pc(FakePc(4466, refuse = "denied"))
        Director.appFront()
        until(8) { Director.error.value != null }
        Director.appFront()
        stays(3) { Director.link.value == LinkState.DISCONNECTED }
        assertEquals(1, obs.hellos)
        assertFalse(Director.looking.value)
    }

    @Test fun `a PC at another address is found by its beacon`() {
        Prefs.update { it.copy(lastIp = "127.0.0.3", lastPcId = "made-up-pc-1") }
        pc(FakePc(4466, ip = "127.0.0.2"))
        val beacon = DatagramSocket(InetSocketAddress("127.0.0.2", 0))
        val bytes = """{"obsdirector":2,"id":"made-up-pc-1","name":"BOOTH-PC","address":"127.0.0.2","port":4466}""".toByteArray()
        var on = true
        val sending = thread(isDaemon = true) {
            while (on) { runCatching { beacon.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName("127.0.0.1"), 4467)) }; Thread.sleep(500) }
        }
        try {
            Director.appFront()
            until(15) { connected(closed = false) }
            assertEquals("127.0.0.2", Prefs.settings.value.lastIp)
            assertEquals("made-up-pc-1", Prefs.settings.value.lastPcId)
        } finally {
            on = false
            sending.join()
            beacon.close()
        }
    }

    @Test fun `a phone that had connected before this was noted is known`() {
        val sp = context.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
        sp.edit().clear().putString("lastIp", "192.0.2.5").putBoolean("walkthroughSeen", true).commit()
        Prefs.init(context)
        assertTrue(Prefs.settings.value.lastPcKnown)
        assertTrue(Prefs.settings.value.connectOnOpen)
        assertNull(Prefs.settings.value.lastPcId.ifEmpty { null })
        sp.edit().clear().putString("lastIp", "192.0.2.5").commit()
        Prefs.init(context)
        assertFalse(Prefs.settings.value.lastPcKnown)
    }
}
