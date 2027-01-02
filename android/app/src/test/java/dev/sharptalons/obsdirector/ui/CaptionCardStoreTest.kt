package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.CaptionLine
import dev.sharptalons.obsdirector.core.CaptionState
import dev.sharptalons.obsdirector.core.CaptionStore
import dev.sharptalons.obsdirector.core.CaptionTrack
import dev.sharptalons.obsdirector.core.CaptionWord
import dev.sharptalons.obsdirector.core.Captions
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.SafeWrite
import dev.sharptalons.obsdirector.core.TrackLine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The card's keys change the captions in one step: what is stored meanwhile stays. */
class CaptionCardStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Before fun fresh() { CaptionStore.forget(); CaptionStore.load(tmp.newFolder("captions")); CaptionRewrite.before.clear() }
    @After fun leave() { SafeWrite.flush(); CaptionStore.forget(); CaptionRewrite.before.clear() }

    private val words = listOf(CaptionWord("Amen.", 0, 500))
    private val had = Captions("c1", "en", 0, 60_000, listOf(CaptionLine("a", 0, 2000, words, true)), tracks = listOf(CaptionTrack("fr")))
    private val translated = listOf(CaptionTrack("fr", listOf(TrackLine("t", listOf("a"), "Amen.", "Amen."))))

    /** [press] while the store is busy taking in a translation */
    private fun whileTranslating(press: () -> Unit) {
        val other = Thread(press)
        synchronized(CaptionStore) {
            other.start()
            while (other.isAlive && other.state != Thread.State.BLOCKED) Thread.sleep(2)
            CaptionStore.save(CaptionStore.of("c1")!!.copy(tracks = translated))
        }
        other.join()
        assertEquals(translated, CaptionStore.of("c1")!!.tracks)
    }

    @Test fun writeThemAgain() {
        CaptionStore.save(had)
        whileTranslating { CaptionRewrite.ask("c1") }
    }

    @Test fun tryAgain() {
        CaptionStore.save(had.copy(letGo = listOf("a")))
        val c = Clip("c1", 0, 60_000, createdAt = 1)
        whileTranslating { captionDo(CaptionAct.AGAIN, Recording("s", 0, clips = listOf(c)), c) {} }
    }

    @Test fun aWritingThatFailed() {
        CaptionStore.save(had.copy(letGo = listOf("a")))
        whileTranslating { CaptionRewrite.settle("c1", CaptionState.Failed("no")) }
    }

    @Test fun theWarningSaysWhatIsReplaced() {
        assertEquals("They are generated again from the audio.", rewriteWords(had.copy(lines = listOf(CaptionLine("a", 0, 2000, words)))))
        assertEquals("Your corrections will be replaced.", rewriteWords(had))
        val both = had.copy(tracks = listOf(CaptionTrack("fr", listOf(TrackLine("t", listOf("a"), "Amen.", "Amen.", dev.sharptalons.obsdirector.core.TrackState.CORRECTED)))))
        assertEquals("Your corrections to the captions will be replaced. Corrected translations are kept.", rewriteWords(both))
    }
}
