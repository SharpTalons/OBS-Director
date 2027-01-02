package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.Task
import dev.sharptalons.obsdirector.core.WorkKey
import dev.sharptalons.obsdirector.core.WorkKind
import dev.sharptalons.obsdirector.core.WorkState
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which way each key of the Queue page goes. */
class QueuePressTest {
    @Test fun `each key has its own way`() {
        val went = ArrayList<String>()
        val acts = QueueActs(again = { went += "again ${it.clipId}" }, generate = { went += "generate ${it.clipId}" }, connect = { went += "connect" },
            freeSpace = { went += "space" }, settings = { went += "settings" }, tryRoom = { went += "room $it" })
        val t = Task("x", WorkKind.EXTRACT, "Welcome", state = WorkState.NEEDS_YOU, clipId = "c7")
        for (k in WorkKey.entries) queuePress(t, k, acts)
        // a video with no room asks whether there is room by now
        queuePress(t.copy(kind = WorkKind.SEND, bytes = 500), WorkKey.TRY_AGAIN, acts)
        assertEquals(listOf("again c7", "space", "connect", "generate c7", "generate c7", "settings", "again c7", "room 500"), went)
    }
}
