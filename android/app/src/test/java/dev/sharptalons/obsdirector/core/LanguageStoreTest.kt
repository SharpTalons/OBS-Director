package dev.sharptalons.obsdirector.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

class LanguageStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val plain = mapOf("model" to ByteArray(200_000) { (it * 31).toByte() }, "lex" to "a list".toByteArray(), "vocab" to "words".toByteArray())
    private val packed = plain.mapValues { (_, b) -> ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray() }
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** the server: it carries on from where asked, can break off after [breakAfter] bytes, or give the wrong bytes */
    private inner class Server : CaptionModel.Net {
        var breakAfter = Int.MAX_VALUE
        var wrong = false
        var wifi = true
        val asked = ArrayList<String?>()
        override fun online() = true
        override fun unmetered() = wifi
        override fun connect(url: URL): HttpURLConnection {
            val name = url.path.substringAfterLast('/').removeSuffix(".gz")
            var body = packed.getValue(name)
            if (wrong) body = body.copyOf().also { it[it.size - 1]++ }
            return object : HttpURLConnection(url) {
                var from: String? = null
                override fun connect() {}
                override fun disconnect() {}
                override fun usingProxy() = false
                override fun setRequestProperty(key: String, value: String) { if (key == "Range") from = value }
                override fun getResponseCode() = if (from == null) 200 else 206
                override fun getInputStream(): InputStream {
                    asked += from
                    val start = from?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                    val end = minOf(body.size, if (breakAfter == Int.MAX_VALUE) body.size else start + breakAfter)
                    return ByteArrayInputStream(body.copyOfRange(start, end))
                }
            }
        }
    }

    private val server = Server()
    private lateinit var folder: File

    @Before fun fresh() {
        Languages.forTests = mapOf("en-fr" to plain.map { (n, b) ->
            Languages.File("en-fr", n, packed.getValue(n).size.toLong(), sha(packed.getValue(n)), b.size.toLong(), sha(b), "https://example.org/$n.gz")
        })
        folder = tmp.newFolder("translate-models")
        LanguageStore.forTests(folder, null, server)
    }

    @After fun leave() {
        LanguageStore.settle()
        Languages.forTests = null
    }

    private fun get() { LanguageStore.download(listOf("en-fr")); LanguageStore.settle() }
    private fun files() = folder.walk().filter { it.isFile }.map { it.name }.toSet()

    @Test fun downloadedUnpackedAndCheckedThenOnThisPhone() {
        get()
        assertTrue(LanguageStore.ready("en-fr"))
        assertEquals(plain.keys, files())
        assertEquals(plain.values.sumOf { it.size.toLong() }, LanguageStore.state("en-fr").size)
    }

    @Test fun aBrokenDownloadCarriesOnFromWhereItStopped() {
        server.breakAfter = 50
        get()
        assertFalse(LanguageStore.ready("en-fr"))
        assertEquals("The connection was lost", LanguageStore.state("en-fr").why)
        assertTrue(files().any { it.endsWith(".part") })
        server.breakAfter = Int.MAX_VALUE
        get()
        assertTrue(server.asked.contains("bytes=50-"))
        assertTrue(LanguageStore.ready("en-fr"))
    }

    @Test fun wrongBytesAreThrownAwayAndSaid() {
        server.wrong = true
        get()
        assertTrue(LanguageStore.state("en-fr").damaged)
        assertFalse(LanguageStore.ready("en-fr"))
        assertEquals(emptySet<String>(), files())
    }

    @Test fun notOnWifiItWaitsForThePersonsWord() {
        server.wifi = false
        get()
        assertTrue(LanguageStore.state("en-fr").mobile)
        LanguageStore.download(listOf("en-fr"), anyNetwork = true)
        LanguageStore.settle()
        assertTrue(LanguageStore.ready("en-fr"))
    }

    @Test fun cancelAndRemoveLeaveNothingAndRemoveSaysWhatItFreed() {
        server.breakAfter = 50
        get()
        LanguageStore.cancel(listOf("en-fr"))
        LanguageStore.settle()
        assertEquals(emptySet<String>(), files())
        assertEquals(LanguageStore.Direction(), LanguageStore.state("en-fr"))
        server.breakAfter = Int.MAX_VALUE
        get()
        assertEquals(plain.values.sumOf { it.size.toLong() }, LanguageStore.remove(listOf("en-fr")))
        LanguageStore.settle()
        assertEquals(emptySet<String>(), files())
        assertFalse(LanguageStore.ready("en-fr"))
    }

    @Test fun downloadStraightAfterRemoveFetchesAgain() {
        get()
        LanguageStore.remove(listOf("en-fr"))
        get()
        assertTrue(LanguageStore.ready("en-fr"))
        assertEquals(plain.keys, files())
    }

    private fun blocked(name: String): java.util.concurrent.CountDownLatch {
        val go = java.util.concurrent.CountDownLatch(1)
        val f = LanguageStore.javaClass.getDeclaredField(name).apply { isAccessible = true }
        (f.get(LanguageStore) as java.util.concurrent.ExecutorService).execute { go.await() }
        return go
    }

    @Test fun whatThePagesShowIsKeptNotListedAsTheyDraw() {
        get()
        val said = LanguageStore.summary(LanguageStore.all.value)
        // gone behind the store's back: a page that listed the folder would say something else
        folder.deleteRecursively()
        assertEquals(said, LanguageStore.summary(LanguageStore.all.value))
        assertEquals(plain.values.sumOf { it.size.toLong() }, LanguageStore.state("en-fr").size)
    }

    @Test fun removeChangesTheRowAtOnceAndDeletesElsewhere() {
        get()
        val go = blocked("remover")
        try {
            LanguageStore.remove(listOf("en-fr"))
            assertFalse(LanguageStore.ready("en-fr"))
            assertEquals("not deleted on this thread", plain.size, files().size)
        } finally {
            // (a failure mustn't leave the thread held for the next test)
            go.countDown()
        }
        LanguageStore.settle()
        assertEquals(emptySet<String>(), files())
    }

    @Test fun theDownloadsRunNumbersAreReadWithoutTheLockSafely() {
        val f = LanguageStore.javaClass.getDeclaredField("runs").apply { isAccessible = true }
        assertTrue(f.get(LanguageStore) is java.util.concurrent.ConcurrentMap<*, *>)
    }
}
