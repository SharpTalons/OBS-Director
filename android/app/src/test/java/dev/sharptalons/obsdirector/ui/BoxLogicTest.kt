package dev.sharptalons.obsdirector.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoxLogicTest {
    // ---------------------------------------------------------------- Desk: runs of marked clips

    private data class R(val key: String, val clip: Boolean)
    private fun fold(vararg rows: R, open: Set<String> = emptySet()) = foldMarks(rows.toList(), { it.clip }, { it.key }, open)
    private fun show(f: List<Folded<R>>) = f.joinToString(" ") { when (it) { is Folded.One -> it.item.key; is Folded.Run -> "[${it.count}:${it.hidden.joinToString(",") { h -> h.key }}]" } }

    @Test fun aRunOfClipsFoldsWithTheNewestShown() {
        val f = fold(R("m1", false), R("c1", true), R("c2", true), R("c3", true), R("c4", true), R("m2", false))
        assertEquals("m1 [4:c1,c2,c3] c4 m2", show(f))
        assertEquals("c1", (f[1] as Folded.Run).key)
    }

    @Test fun aLoneClipAndMessagesBetweenDontFold() {
        assertEquals("c1 m1 c2", show(fold(R("c1", true), R("m1", false), R("c2", true))))
        // two runs, each folded on its own
        assertEquals("[2:c1] c2 m1 [3:c3,c4] c5", show(fold(R("c1", true), R("c2", true), R("m1", false), R("c3", true), R("c4", true), R("c5", true))))
    }

    @Test fun anOpenedRunStaysOpen() {
        assertEquals("c1 c2 c3", show(fold(R("c1", true), R("c2", true), R("c3", true), open = setOf("c1"))))
    }

    @Test fun nothingToFold() { assertTrue(fold().isEmpty()) }

    // ---------------------------------------------------------------- Desk: names

    @Test fun aNameKeepsOneColourWhateverItsCapitalsOrSpaces() {
        val a = nameInkIndex("Kofi")
        assertEquals(a, nameInkIndex("kofi"))
        assertEquals(a, nameInkIndex("  KOFI "))
        repeat(50) { i -> assertTrue(nameInkIndex("Phone $i") in 0 until NAME_INKS) }
        // not everyone the same colour
        assertTrue((0 until 20).map { nameInkIndex("Person $it") }.toSet().size > 3)
    }

    @Test fun initials() {
        assertEquals("A", initialOf("Ama's phone"))
        assertEquals("O", initialOf("  obs desk"))
        assertEquals("?", initialOf(" "))
    }

    @Test fun alertCardsLinkOnlyWhereStreamAndPcSaysMore() {
        assertEquals("stream", alertGroup("alert-drops-1766570000000"))
        assertEquals("pc", alertGroup("alert-disk-1766570000000"))
        assertNull(alertGroup("alert-silence-1766570000000"))
        assertNull(alertGroup("alert-rec-1"))
    }

    // ---------------------------------------------------------------- Edit note: tags

    @Test fun tagsAreSortedOnlyAsTheSheetOpens() {
        val all = listOf("key", "sermon", "funny", "Pastor Mensah")
        val order = tagOrder(listOf("Pastor Mensah", "sermon"), all)
        assertEquals(listOf("Pastor Mensah", "sermon", "key", "funny"), order)
        // ticking and unticking while open changes nothing in the order (the sheet keeps the list it opened with);
        // a new tag joins at the end, where it was typed
        val (after, t) = withNewTag(order, " Christmas ")!!
        assertEquals("Christmas", t)
        assertEquals(order + "Christmas", after)
        // one already there keeps its place and spelling, whatever capitals it was typed in
        val (same, had) = withNewTag(after, "SERMON")!!
        assertEquals(after, same); assertEquals("sermon", had)
        assertNull(withNewTag(order, "   "))
    }

    @Test fun aTagTypedButNotAddedCountsAndIsSaved() {
        assertFalse(noteChanged("Hi", listOf("sermon"), "Hi ", listOf("Sermon"), ""))
        assertTrue(noteChanged("Hi", listOf("sermon"), "Hi", listOf("sermon"), "Christmas"))
        assertFalse(noteChanged("Hi", listOf("sermon"), "Hi", listOf("sermon"), "Sermon"))
        assertTrue(noteChanged("", emptyList(), "Welcome", emptyList(), ""))
        assertEquals(listOf("sermon", "Christmas"), tagsToSave(listOf("sermon"), " Christmas "))
        assertEquals(listOf("sermon"), tagsToSave(listOf("sermon"), "SERMON"))
    }

    // ---------------------------------------------------------------- Edit note: next clip without a note

    private data class C(val id: String, val note: String)

    @Test fun nextClipWithoutANoteGoesOnThenWrapsAround() {
        val s = listOf(C("1", "Welcome"), C("2", ""), C("3", "Choir"), C("4", ""))
        assertEquals("4", nextWithoutNote(s, "2", { it.id }, { it.note })?.id)
        assertEquals("2", nextWithoutNote(s, "4", { it.id }, { it.note })?.id)
        assertEquals("2", nextWithoutNote(s, "1", { it.id }, { it.note })?.id)
        // noted while the sheet was open: not come back to; none left: no key
        assertNull(nextWithoutNote(s, "2", { it.id }, { it.note }, noted = setOf("4")))
        assertNull(nextWithoutNote(listOf(C("1", "")), "1", { it.id }, { it.note }))
        assertEquals("2 of 4", placeIn(s, "2") { it.id })
        assertNull(placeIn(listOf(C("1", "")), "1") { it.id })
    }

    @Test fun aWholeServiceInOneGo() {
        val s = mutableListOf(C("1", ""), C("2", ""), C("3", "Choir"), C("4", ""))
        var at = "1"; val visited = mutableListOf(at); val noted = mutableSetOf<String>()
        while (true) {
            s[s.indexOfFirst { it.id == at }] = C(at, "Named $at"); noted += at
            at = nextWithoutNote(s, at, { it.id }, { it.note }, noted)?.id ?: break
            visited += at
        }
        assertEquals(listOf("1", "2", "4"), visited)
        assertTrue(s.all { it.note.isNotBlank() })
    }

    // ---------------------------------------------------------------- Connect, Download

    @Test fun addressChecks() {
        assertNull(addressProblem("192.168.1.24"))
        assertNull(addressProblem(" 10.0.0.5 "))
        assertNotNull(addressProblem(""))
        assertNotNull(addressProblem("192.168.1"))
        assertNotNull(addressProblem("192.168.1.256"))
        assertNotNull(addressProblem("192..1.2"))
        assertTrue(addressProblem("1.2.3")!!.contains("four numbers with dots"))
    }

    @Test fun enoughRoomForADownload() {
        val mb = 1L shl 20
        assertTrue(enoughRoom(429 * mb, 18_000 * mb, 128_000 * mb))
        // it would leave less than what the phone keeps free
        assertFalse(enoughRoom(429 * mb, 700 * mb, 128_000 * mb))
        assertTrue(enoughRoom(400 * mb, 700 * mb, 128_000 * mb))
        // storage unknown: never stops it
        assertTrue(enoughRoom(5_000 * mb, 0, 0))
    }

    // ---------------------------------------------------------------- Connect: leaving a PC

    @Test fun leavingAPcSaysWhatEndsOrAsksNothing() {
        assertNull(leaveWarning(null, false))
        assertEquals(listOf("Clip 5, running now, ends and is saved."), leaveWarning("Clip 5", false))
        assertEquals(listOf("This phone stops keeping the session's sound and clips from OBS's recording."), leaveWarning(null, true))
        assertEquals(2, leaveWarning("Clip 5", true)!!.size)
    }

    @Test fun thePcsPinWordsShowOnlyWhenTheySayMore() {
        assertFalse(pinWordsAddSomething("This booth needs its PIN."))
        assertFalse(pinWordsAddSomething("Enter the booth's 4-digit PIN to connect to BOOTH-PC."))
        assertFalse(pinWordsAddSomething(" "))
        assertTrue(pinWordsAddSomething("The booth is locked until 18:00."))
    }
}
