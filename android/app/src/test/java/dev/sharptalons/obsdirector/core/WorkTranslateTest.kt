package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.core.WorkState.NEEDS_YOU
import dev.sharptalons.obsdirector.core.WorkState.STOPPED
import dev.sharptalons.obsdirector.core.WorkState.WAITING
import dev.sharptalons.obsdirector.core.WorkState.WORKING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Translating captions and downloading languages on the Queue page. */
class WorkTranslateTest {
    private val now = 1_800_000_000_000L
    private val clips = mapOf("1" to ClipFact("Welcome", "Sunday 20 December · 10:00", now, "a.mkv", 60.0))
    private val french = Translation("1", "fr", "French", pending = true)
    private fun input(vararg t: Translation, captions: Map<String, CaptionState> = emptyMap()) =
        WorkInput(now = now, clips = clips, translations = t.toList(), captions = captions)
    private fun one(t: Translation) = WorkQueue.tasks(input(t)).single()

    @Test fun `each state of a translation has its section, words and keys`() {
        val working = one(french.copy(working = true, percent = 40))
        assertEquals(listOf(WORKING, 40, "Welcome", "Translating to French", true), listOf(working.state, working.percent, working.name, working.words, working.cancel))
        val held = one(french.copy(hold = "Waiting until you stop monitoring", canForce = true))
        assertEquals(listOf(WAITING, "Waiting until you stop monitoring", Cause.MONITORING, WorkKey.TRANSLATE_NOW, true),
            listOf(held.state, held.why, held.cause, held.action, held.cancel))
        val memory = one(french.copy(failed = Translator.NO_MEMORY))
        assertEquals(listOf(NEEDS_YOU, WorkKey.TRANSLATE_NOW), listOf(memory.state, memory.action))
        val failed = one(french.copy(failed = "Couldn't translate"))
        assertEquals(listOf(NEEDS_YOU, "Couldn't translate", WorkKey.TRY_AGAIN), listOf(failed.state, failed.why, failed.action))
        assertTrue(WorkBrain.dismissable(failed))
        val stopped = one(french.copy(stopped = true))
        assertEquals(listOf(STOPPED, "Translation cancelled", WorkKey.DO_IT), listOf(stopped.state, stopped.why, stopped.action))
        assertEquals("Waiting for the download", one(french.copy(missing = listOf(CaptionModel.State(percent = 10)))).why)
        assertEquals("French isn't on this phone", one(french.copy(missing = listOf(CaptionModel.State()))).why)
        assertNull(one(french.copy(cantRun = true)).action)
        assertTrue(WorkQueue.tasks(input(french.copy(pending = false))).isEmpty())
        // a clip that isn't here says nothing
        assertTrue(WorkQueue.tasks(input(french.copy(clipId = "gone"))).isEmpty())
    }

    @Test fun `captions followed by a translation are one row with both steps`() {
        val row = WorkQueue.tasks(input(french.copy(pending = false), captions = mapOf("1" to CaptionState.Making(30)))).single()
        assertEquals(listOf(WorkKind.CAPTIONS, WORKING, "cap:1"), listOf(row.kind, row.state, row.id))
        assertEquals(listOf("Generating captions", "Translating to French"), row.steps.map { it.words })
        assertEquals(listOf(30, null), row.steps.map { it.percent })
        // and then the second step, the first ticked
        val after = WorkQueue.tasks(input(french.copy(working = true, percent = 20)).copy(captioned = setOf("1"))).single()
        assertEquals(listOf("Generating captions" to true, "Translating to French" to false), after.steps.map { it.words to it.done })
        assertEquals("tr:1|fr", after.id)
        // two languages follow one another in one row
        val two = WorkQueue.tasks(input(french.copy(working = true), Translation("1", "de", "German", true))).single()
        assertEquals(listOf("Translating to French", "Translating to German"), two.steps.map { it.words })
    }

    @Test fun `what was translated is kept as done, and the brain ticks the captions before it`() {
        val brain = WorkBrain(object : WorkBrain.Store {
            override fun read(): String? = null
            override fun write(text: String) {}
            override fun speeds(kind: String) = ""
            override fun keepSpeeds(kind: String, text: String) {}
        })
        fun look(i: WorkInput) = brain.look(i, true, true).tasks
        look(input(french.copy(pending = false), captions = mapOf("1" to CaptionState.Making(90))))
        val next = look(input(french.copy(working = true), captions = mapOf("1" to CaptionState.Ready(Captions("1", "en", 0, 1, emptyList())))))
        assertEquals(listOf("Generating captions", "Translating to French"), next.single { it.state == WORKING }.steps.map { it.words })
        val end = look(input(french.copy(pending = false), captions = mapOf("1" to CaptionState.Ready(Captions("1", "en", 0, 1, emptyList())))))
        assertTrue(end.any { it.state == WorkState.DONE && it.why == "Translated to French" })
    }

    @Test fun `a language's download has its own row`() {
        fun of(s: CaptionModel.State) = WorkQueue.tasks(WorkInput(now = now, downloads = listOf(Download("lang-en-fr", "French", s, 50, language = true)))).singleOrNull()
        val coming = of(CaptionModel.State(percent = 30))!!
        assertEquals(listOf(WORKING, 30, "French", "Language download", true), listOf(coming.state, coming.percent, coming.name, coming.words, coming.cancel))
        val wifi = of(CaptionModel.State(why = "Not on Wi-Fi", mobile = true))!!
        assertEquals(listOf(WAITING, true), listOf(wifi.state, wifi.cancel))
        assertNull(wifi.action)
        val failed = of(CaptionModel.State(why = "Not enough room: 90 MB is needed"))!!
        assertEquals(listOf(NEEDS_YOU, WorkKey.TRY_AGAIN), listOf(failed.state, failed.action))
        assertNull(of(CaptionModel.State(ready = true)))
    }

    @Test fun `several that wait for one thing are one card with Translate now`() {
        val held = french.copy(hold = "Waiting until you stop monitoring", canForce = true)
        val tasks = WorkQueue.tasks(input(held).copy(clips = clips + ("2" to clips.getValue("1")), translations = listOf(held, held.copy(clipId = "2"))))
        assertEquals(WorkKey.TRANSLATE_NOW, WorkQueue.fold(tasks).single().act)
    }
}
