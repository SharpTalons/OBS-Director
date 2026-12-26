package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PermissionsTest {
    private val all = needsFor(35, voice = true)

    @Test fun theRowsOfEachAndroidVersion() {
        assertEquals(listOf(Need.FILES, Need.NOTIFICATIONS, Need.BACKGROUND, Need.OVERLAY, Need.MIC, Need.UPDATES), all)
        assertEquals(all, needsFor(33, voice = true))
        // notifications need no asking before Android 13
        for (sdk in listOf(29, 30, 32)) assertEquals(all - Need.NOTIFICATIONS, needsFor(sdk, voice = true))
        // no speech recognizer, no microphone row
        assertEquals(all - Need.MIC, needsFor(35, voice = false))
    }

    @Test fun allowAllAsksEachOnceInOrder() {
        val allowed = mutableSetOf(Need.BACKGROUND)
        val asked = mutableSetOf<Need>()
        val order = ArrayList<Need>()
        while (true) {
            val next = nextNeed(all, allowed, asked) ?: break
            order += next
            asked += next
            // the overlay is refused: not asked again in this run
            if (next != Need.OVERLAY) allowed += next
        }
        assertEquals(listOf(Need.FILES, Need.NOTIFICATIONS, Need.OVERLAY, Need.MIC, Need.UPDATES), order)
        assertNull(nextNeed(all, allowed, asked))
        // another run asks for what is left
        assertEquals(Need.OVERLAY, nextNeed(all, allowed, emptySet()))
    }

    @Test fun theMainKey() {
        assertEquals("Allow all", setupKey(all, emptySet(), ran = false))
        assertEquals("Allow all", setupKey(all, setOf(Need.FILES), ran = false))
        assertEquals("Continue", setupKey(all, setOf(Need.FILES), ran = true))
        assertEquals("Continue", setupKey(all, all.toSet(), ran = false))
    }

    @Test fun settingsLine() {
        assertEquals("All allowed", allowedLine(all, all.toSet()))
        assertEquals("2 not allowed", allowedLine(all, all.toSet() - Need.MIC - Need.OVERLAY))
    }
}
