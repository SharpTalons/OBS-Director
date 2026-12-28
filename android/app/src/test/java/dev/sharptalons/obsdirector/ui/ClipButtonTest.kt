package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.DockAction
import dev.sharptalons.obsdirector.core.DockIn
import dev.sharptalons.obsdirector.core.NoVideo
import dev.sharptalons.obsdirector.core.dockSays
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The one Start clip button: what a tap, a hold and an early release do, its words, and when its pill speaks. */
class ClipButtonTest {
    @Test fun `letting go early starts a clip, or ends the running one`() {
        assertEquals(ClipPress.START, onLetGo(wasRunning = false, running = false, enabled = true))
        assertEquals(ClipPress.END, onLetGo(wasRunning = true, running = true, enabled = true))
        // a running clip can be ended even when a new one could not start
        assertEquals(ClipPress.END, onLetGo(wasRunning = true, running = true, enabled = false))
    }

    @Test fun `disabled, or changed under the finger, does nothing`() {
        assertEquals(ClipPress.NOTHING, onLetGo(wasRunning = false, running = false, enabled = false))
        assertEquals(ClipPress.NOTHING, onLetGo(wasRunning = false, running = true, enabled = true))
        assertEquals(ClipPress.NOTHING, onLetGo(wasRunning = true, running = false, enabled = true))
    }

    @Test fun `a second of holding is Clip that, or says why`() {
        assertEquals(ClipPress.CLIP_THAT, onHeld(running = false, enabled = true, canClip = true))
        assertEquals(ClipPress.SAY_WHY, onHeld(running = false, enabled = true, canClip = false))
        assertEquals(ClipPress.SAY_WHY, onHeld(running = false, enabled = false, canClip = false))
    }

    @Test fun `holding while a clip runs is nothing special`() {
        assertNull(onHeld(running = true, enabled = true, canClip = false))
    }

    @Test fun `the words follow the setting`() {
        assertEquals("Hold: last 30 s", holdHint(30))
        assertEquals("Hold: last 1 min", holdHint(60))
        assertEquals("Clip that, save the last 15 seconds", clipThatName(15))
        assertEquals("Clip that, save the last 30 seconds", clipThatName(30))
        assertEquals("Clip that, save the last 1 minute", clipThatName(60))
    }

    private val idle = DockIn(false, 0, "Clip 3", "", false, false, null, connected = true, lost = false, pcName = "PC", obsClosed = false, hasSession = true)

    @Test fun `the pill is there only with something to say`() {
        assertNull(dockSays(idle))
        for (d in listOf(idle.copy(running = true, startedAt = "11:00:00"), idle.copy(running = true, stillMin = 10), idle.copy(undoable = true),
            idle.copy(notePending = true), idle.copy(saved = "Clip 2 saved"), idle.copy(connected = false), idle.copy(lost = true),
            idle.copy(obsClosed = true), idle.copy(hasSession = false), idle.copy(noVideo = NoVideo.NOT_RECORDING))) assertNotNull("$d", dockSays(d))
        assertEquals(DockAction.CANCEL, dockSays(idle.copy(running = true))!!.action)
        assertEquals(DockAction.KEEP_GOING, dockSays(idle.copy(running = true, stillMin = 10))!!.action)
        assertEquals(DockAction.UNDO, dockSays(idle.copy(undoable = true))!!.action)
        assertEquals(DockAction.ADD_NOTE, dockSays(idle.copy(notePending = true))!!.action)
    }
}
