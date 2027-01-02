package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** Each key on a row asks the right thing of the app, for the right clip. */
class WorkKeysTest {
    private val calls = ArrayList<String>()
    private var failed = false
    private var room = false
    private var there = true
    private val keys = WorkKeys(object : WorkApp {
        fun said(c: String) { calls += c }
        override fun extract(file: String, clipId: String) = said("extract $file $clipId")
        override fun sendFailed(key: String) = failed
        override fun sendNeedsRoom(key: String) = room
        override fun sendAgain(key: String) = said("sendAgain $key")
        override fun lookForRoom() = said("lookForRoom")
        override fun fetch(file: String, clipId: String, name: String): Boolean { said("fetch $file $clipId $name"); return there }
        override fun stopSend(key: String) = said("stopSend $key")
        override fun syncAgain(file: String) = said("syncAgain $file")
        override fun syncStop(file: String) = said("syncStop $file")
        override fun save(file: String) = said("save $file")
        override fun saveStop(file: String) = said("saveStop $file")
        override fun lineUp(file: String) = said("lineUp $file")
        override fun captionsAgain(clipId: String) = said("captionsAgain $clipId")
        override fun captionsNow(clipId: String) = said("captionsNow $clipId")
        override fun captionsNext(clipId: String) = said("captionsNext $clipId")
        override fun captionsStop(clipId: String) = said("captionsStop $clipId")
        override fun translateAgain(clipId: String, lang: String) = said("translateAgain $clipId $lang")
        override fun translateNow(clipId: String, lang: String) = said("translateNow $clipId $lang")
        override fun translateStop(clipId: String, lang: String) = said("translateStop $clipId $lang")
        override fun download(pack: String) = said("download $pack")
        override fun downloadStop(pack: String) = said("downloadStop $pack")
        override fun sendList(file: String) = said("sendList $file")
        override fun say(words: String) = said("say $words")
    })

    private fun task(kind: WorkKind, id: String = "x") = Task(id, kind, "Welcome", state = WorkState.NEEDS_YOU, file = "a.mkv", clipId = "c7")

    @Test fun `Try again`() {
        for (k in listOf(WorkKind.EXTRACT, WorkKind.SYNC, WorkKind.SAVE, WorkKind.LINE_UP, WorkKind.CAPTIONS, WorkKind.LIST)) keys.again(task(k))
        keys.again(task(WorkKind.DOWNLOAD, "dl:other"))
        assertEquals(listOf("extract a.mkv c7", "syncAgain a.mkv", "save a.mkv", "lineUp a.mkv", "captionsAgain c7", "sendList a.mkv", "download other"), calls)
    }

    @Test fun `Try again for a video to this phone, by what stopped it`() {
        failed = true; keys.again(task(WorkKind.SEND))
        failed = false; room = true; keys.again(task(WorkKind.SEND))
        room = false; keys.again(task(WorkKind.SEND))
        there = false; keys.again(task(WorkKind.SEND))
        assertEquals(listOf("sendAgain a.mkv|c7", "lookForRoom", "fetch a.mkv c7 Welcome", "fetch a.mkv c7 Welcome", "say Connect to the PC first."), calls)
    }

    @Test fun `Cancel, Generate now and Do this next`() {
        for (k in listOf(WorkKind.SEND, WorkKind.SYNC, WorkKind.SAVE, WorkKind.CAPTIONS)) keys.cancel(task(k))
        keys.cancel(task(WorkKind.DOWNLOAD, "dl:british"))
        // the PC's videos can't be cancelled from here
        keys.cancel(task(WorkKind.EXTRACT))
        keys.generateNow(task(WorkKind.CAPTIONS)); keys.doNext(task(WorkKind.CAPTIONS))
        assertEquals(listOf("stopSend a.mkv|c7", "syncStop a.mkv", "saveStop a.mkv", "captionsStop c7", "downloadStop british", "captionsNow c7", "captionsNext c7"), calls)
    }

    @Test fun `A translation's keys are for its clip and language, and a language download's for that language`() {
        val t = task(WorkKind.TRANSLATE, "tr:c7|fr")
        keys.again(t); keys.generateNow(t); keys.cancel(t)
        keys.again(task(WorkKind.DOWNLOAD, "dl:lang-en-fr")); keys.cancel(task(WorkKind.DOWNLOAD, "dl:lang-en-fr"))
        assertEquals(listOf("translateAgain c7 fr", "translateNow c7 fr", "translateStop c7 fr", "download lang-en-fr", "downloadStop lang-en-fr"), calls)
    }
}
