package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.Settings
import dev.sharptalons.obsdirector.core.StudioProject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsAmountsTest {
    @Test fun aStoredValueBetweenStepsShowsAtTheNearest() {
        assertEquals(3, nearestStep(Amounts.CLIP_LAST, 30))
        assertEquals(3, nearestStep(Amounts.CLIP_LAST, 33))
        assertEquals(0, nearestStep(Amounts.CLIP_LAST, 1))
        assertEquals(7, nearestStep(Amounts.CLIP_LAST, 600))
        assertEquals("halfway: the lower", 1, nearestStep(listOf(1, 2, 4), 3))
    }

    @Test fun theStepsAreTheOnesAsked() {
        assertEquals(listOf(80, 85, 90, 95, 100), Amounts.DUCK)
        assertEquals(listOf(10, 15, 20, 30, 45, 60, 90, 120), Amounts.CLIP_LAST)
        assertEquals(listOf(0, 5, 10, 15, 20, 30, 45, 60), Amounts.REMIND)
        assertEquals("never under a second", 1000, Amounts.HOLD.first())
        assertEquals(listOf(1000, 1500, 2000, 2500, 3000), Amounts.HOLD)
        assertEquals(listOf(0, 5, 10, 15, 20, 30, 45, 60), Amounts.SILENCE)
        assertEquals(listOf(1, 2, 3, 4, 6, 8, 12), Amounts.DISK)
        assertEquals(listOf(25, 50, 100, 200, 300, 500), Amounts.DROPS)
        assertEquals(listOf(0, 5, 10, 15, 20, 25, 30, 40, 50), Amounts.BATTERY)
        assertEquals((0..10).map { it * 10 }, Amounts.TOUCH)
    }

    @Test fun amountsAreSaidInWords() {
        assertEquals("30 seconds", spoken("30 s"))
        assertEquals("1 minute", spoken("1 min"))
        assertEquals("45 minutes", spoken("45 min"))
        assertEquals("1 second", spoken("1 s"))
        assertEquals("1.5 seconds", spoken("1.5 s"))
        assertEquals("1 hour", spoken("1 h"))
        assertEquals("12 hours", spoken("12 h"))
        assertEquals("15 percent", spoken("15%"))
        assertEquals("100 a minute", spoken("100 a minute"))
        assertEquals("Off", spoken("Off"))
    }

    @Test fun clipThatIsNamedTruly() {
        assertEquals("30 s", lastWords(30))
        assertEquals("1 min", lastWords(60))
        assertEquals("90 s", lastWords(90))
        assertEquals("2 min", lastWords(120))
        assertEquals("Hold: last 90 s", holdHint(90))
        assertEquals("Hold: last 2 min", holdHint(120))
    }

    @Test fun eachTouchSoundStepIsLouderThanTheOneBefore() {
        val gains = Amounts.TOUCH.map { FeedbackTokens.tapGain(it) }
        assertEquals(0f, gains.first(), 0f)
        for (i in 1 until gains.size) assertTrue("step $i", gains[i] > gains[i - 1])
        assertEquals(1f, gains.last(), 1e-4f)
    }

    @Test fun averagingIsATwelfthUntilChosen() {
        assertEquals(dev.sharptalons.obsdirector.audio.SpectrumAverage.TWELFTH.ordinal, Settings().spectrumAverage)
    }

    private fun p(key: String, name: String, work: Boolean = true) = StudioProject(key, name = name, dirty = work)

    @Test fun deletingAClipNamesItsProjects() {
        val all = listOf(p("rec|a|1", "Project 1"), p("obs.mkv|a|2", "Choir"), p("rec|b|3", "Other"), p("rec|a|4", "Never touched", work = false),
            p("rec|booth-9|5", "From the booth"))
        assertEquals(listOf("Project 1", "Choir"), projectsGoing(all, listOf("rec" to "a")).sortedByDescending { it })
        assertEquals("a booth project stays while its recording does", 2, projectsGoing(all, listOf("rec" to "a")).size)
        assertEquals(emptyList<String>(), projectsGoing(all, listOf("rec" to "zz")))
        assertEquals(4, projectsGoing(all, listOf("rec" to "a", "rec" to "b"), wholeRecordings = setOf("rec")).size)
        assertNull(projectsQuestion("this clip", false, emptyList()))
    }

    @Test fun theQuestionSaysWhatGoes() {
        val one = projectsQuestion("this clip", false, listOf("Choir"))!!
        assertEquals("Delete this clip and its 1 Clip Studio project?", one.title)
        assertTrue(one.body.startsWith("Choir."))
        assertTrue("Videos already exported stay." in one.body)
        val two = projectsQuestion("this clip", false, listOf("Choir", "Intro"))!!
        assertEquals("Delete this clip and its 2 Clip Studio projects?", two.title)
        assertTrue(two.body.startsWith("Choir and Intro."))
        val five = projectsQuestion("3 clips", true, listOf("A", "B", "C", "D", "E"))!!
        assertEquals("Delete 3 clips and their 5 Clip Studio projects?", five.title)
        assertTrue(five.body.startsWith("A, B, C and 2 more."))
        assertTrue("go with the clips" in five.body)
    }
}
