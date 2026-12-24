package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioEditorTest {
    private val first = StudioProject(key = "r|c", parts = listOf(VideoPart("", 0, 10_000, 0)))
    private fun word(id: String) = WordBlock(id, "text", "hello", fromMs = 0, toMs = 2_000)

    @Test fun undoAndRedoStepOverEdits() {
        var now = 1_000L
        val e = StudioEditor(first) { now++ }
        assertFalse(e.canUndo); assertFalse(e.canRedo)
        e.edit { copy(words = words + word("1")) }
        e.edit { copy(words = words + word("2")) }
        assertTrue(e.canUndo); assertFalse(e.canRedo)
        assertEquals(listOf("1", "2"), e.project.words.map { it.id })
        assertTrue(e.project.dirty)
        assertEquals(1_001L, e.project.updatedAt)
        e.undo()
        assertEquals(listOf("1"), e.project.words.map { it.id })
        assertTrue(e.canRedo)
        e.undo()
        assertEquals(emptyList<WordBlock>(), e.project.words)
        assertFalse(e.canUndo)
        e.undo() // nothing more: nothing happens
        e.redo(); e.redo()
        assertEquals(listOf("1", "2"), e.project.words.map { it.id })
        assertFalse(e.canRedo)
        // a new edit after an undo drops what could have been redone
        e.undo()
        e.edit { copy(words = words + word("3")) }
        assertFalse(e.canRedo)
        assertEquals(listOf("1", "3"), e.project.words.map { it.id })
    }

    @Test fun aGestureIsOneStep() {
        val e = StudioEditor(first.copy(words = listOf(word("1"))))
        e.begin()
        for (i in 1..30) e.drag { copy(words = words.map { it.copy(x = i / 100f) }) }
        assertEquals(0.3f, e.project.words[0].x, 0.0001f)
        assertFalse(e.canUndo)       // not a step yet
        e.commit()
        assertTrue(e.canUndo)
        e.undo()
        assertEquals(-1f, e.project.words[0].x, 0f)   // all thirty moves at once
        assertFalse(e.canUndo)
        e.redo()
        assertEquals(0.3f, e.project.words[0].x, 0.0001f)
    }

    @Test fun aGestureThatChangedNothingIsNoStep() {
        val e = StudioEditor(first)
        e.begin(); e.drag { copy(fill = true) }; e.commit()
        assertFalse(e.canUndo)
        e.edit { copy(zoom = zoom) }
        assertFalse(e.canUndo)
        assertFalse(e.project.dirty)
    }

    @Test fun cancelPutsEverythingBack() {
        val e = StudioEditor(first)
        e.begin(); e.drag { copy(words = listOf(word("1"))) }; e.drag { copy(small = true) }
        e.setPlayhead(4_000)
        e.cancel()
        assertEquals(first.copy(playheadMs = 4_000), e.project)
        assertFalse(e.canUndo); assertFalse(e.dragging)
    }

    @Test fun playheadAndFileNameAreNeverSteps() {
        val e = StudioEditor(first)
        e.setPlayhead(7_000); e.setFileName("Sunday")
        assertFalse(e.canUndo)
        e.edit { copy(words = listOf(word("1"))) }
        e.setPlayhead(9_000); e.setFileName("Sunday 2")
        e.undo()
        // undoing the words leaves where the playhead is and what the file is called
        assertEquals(emptyList<WordBlock>(), e.project.words)
        assertEquals(9_000L, e.project.playheadMs)
        assertEquals("Sunday 2", e.project.fileName)
        e.redo()
        assertEquals(9_000L, e.project.playheadMs)
        assertEquals(1, e.project.words.size)
    }

    @Test fun anEditDuringAGestureIsPartOfIt() {
        val e = StudioEditor(first)
        e.begin()
        e.edit { copy(small = true) }
        e.edit { copy(fill = false) }
        e.commit()
        e.undo()
        assertFalse(e.project.small); assertTrue(e.project.fill)
        assertFalse(e.canUndo)
    }

    @Test fun undoWhileAGestureIsOpenEndsItFirst() {
        val e = StudioEditor(first)
        e.begin(); e.drag { copy(small = true) }
        e.undo()
        assertFalse(e.project.small)
        assertFalse(e.dragging)
    }

    @Test fun aHundredStepsAreKept() {
        val e = StudioEditor(first)
        for (i in 1..130) e.edit { copy(playheadMs = 0, soundVolume = i / 100f) }
        var undone = 0
        while (e.canUndo) { e.undo(); undone++ }
        assertEquals(StudioEditor.MAX_STEPS, undone)
        assertEquals(0.30f, e.project.soundVolume, 0.0001f)   // 130 - 100 steps back
    }

    @Test fun markCleanIsNotAStep() {
        val e = StudioEditor(first)
        e.edit { copy(small = true) }
        assertTrue(e.project.dirty)
        e.markClean()
        assertFalse(e.project.dirty)
        e.undo()
        assertTrue(e.project.dirty)
    }
}
