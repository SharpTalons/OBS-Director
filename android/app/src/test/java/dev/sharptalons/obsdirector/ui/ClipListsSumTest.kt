package dev.sharptalons.obsdirector.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Several recordings' clip lists said as one, in an open session's one line. */
class ClipListsSumTest {
    private fun state(sentAt: String?, now: String = "1", connected: Boolean = true, controller: Boolean = true, sending: Boolean = false, failed: String? = null) =
        clipListState(mapOf("c" to now), connected, controller, true, true, sentAt, mapOf("c" to "1"), listOf("c"), sending, failed)

    private val latest = state("20:07")
    private val new = state(null)
    private val changed = state("19:00", now = "2")

    private fun sum(vararg s: ListState, controller: Boolean = true) = sumListStates(s.toList(), controller, "20:07")

    private fun check(s: ListState, kind: ListKind, words: String, key: String, name: String? = null) {
        assertEquals(kind, s.kind); assertEquals(words, s.words); assertEquals(key, s.key)
        if (name != null) assertEquals(name, s.keyName)
    }

    @Test fun lockedSaysItsReasonBeforeAnythingElse() {
        val locked = state(null, connected = false)
        check(sum(locked, state(null, sending = true), locked), ListKind.LOCKED, "Connect to the PC to send the clip list.", "")
    }

    @Test fun beingSentHasNoKey() {
        check(sum(latest, state(null, sending = true), state(null, failed = "No.")), ListKind.SENDING, "Updating…", "")
    }

    @Test fun oneFailureSaysItsOwnWords() {
        check(sum(latest, state(null, failed = "The PC didn't answer."), new), ListKind.FAILED, "The PC didn't answer.", "Try again",
            "Try sending 2 clip lists to the PC again")
    }

    @Test fun moreFailuresAreCounted() {
        check(sum(state(null, failed = "A."), state("19:00", failed = "B.")), ListKind.FAILED, "2 clip lists couldn't be sent", "Try again")
    }

    @Test fun newOnes() {
        check(sum(new, new, new), ListKind.NEW, "Not on the PC yet", "Send", "Send 3 clip lists to the PC")
        check(sum(latest, new), ListKind.NEW, "1 clip list isn't on the PC yet", "Send", "Send 1 clip list to the PC")
        check(sum(latest, new, new), ListKind.NEW, "2 clip lists aren't on the PC yet", "Send")
    }

    @Test fun olderOnes() {
        check(sum(latest, changed), ListKind.CHANGED, "The PC has 1 older clip list", "Update the PC", "Update 1 clip list on the PC")
        check(sum(changed, changed), ListKind.CHANGED, "The PC has 2 older clip lists", "Update the PC")
    }

    @Test fun newAndOlderTogether() {
        check(sum(latest, new, changed), ListKind.CHANGED, "2 clip lists to send", "Send", "Send 2 clip lists to the PC")
    }

    @Test fun allSent() {
        check(sum(latest, latest), ListKind.LATEST, "The PC has your latest clip lists · 20:07", "Clip list")
    }

    @Test fun aListenerHearsOfTheBooth() {
        val n = state(null, controller = false)
        val old = state("19:00", now = "2", controller = false)
        check(sum(n, n, controller = false), ListKind.NEW, "The booth doesn't have it yet", "Send", "Send 2 clip lists to the booth")
        check(sum(state("20:07", controller = false), n, controller = false), ListKind.NEW, "1 clip list isn't on the booth yet", "Send")
        check(sum(old, old, controller = false), ListKind.CHANGED, "The booth has 2 older clip lists", "Update the booth")
    }

    @Test fun aRowsShortWords() {
        assertEquals("3 clips · on the PC, 20:07", listRowWords(latest, 3, "20:07", true))
        assertEquals("2 clips · not on the PC yet", listRowWords(new, 2, null, true))
        assertEquals("4 clips · older on the PC", listRowWords(changed, 4, "19:00", true))
        assertEquals("1 clip · couldn't be sent", listRowWords(state(null, failed = "No."), 1, null, true))
    }
}
