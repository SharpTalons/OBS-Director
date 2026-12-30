package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.CaptionModel
import dev.sharptalons.obsdirector.core.CaptionSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionSetupTest {
    @Test fun theSettingsRowSaysOnAndTheLanguage() {
        assertEquals("On · British English", captionsValue(true, true, "en"))
        assertEquals("On · French", captionsValue(true, true, "fr"))
        assertEquals("On · British English · may be slow on this phone", captionsValue(true, true, "en", slow = true))
        assertEquals("Off · may be slow on this phone", captionsValue(true, false, "en", slow = true))
        assertEquals("Off", captionsValue(true, false, "en"))
        assertEquals("This phone can't generate captions", captionsValue(false, true, "en", slow = true))
    }

    @Test fun britishEnglishAloneUntilTheOtherLanguagesAreHere() {
        assertEquals(listOf("en" to "British English"), CaptionSettings.choices(false))
        val all = CaptionSettings.choices(true)
        assertEquals(listOf("en" to "British English", "es" to "Spanish", "fr" to "French"), all.take(3))
        assertEquals("auto" to "Find out by itself", all.last())
        assertEquals(101, all.size)
        assertEquals(all.size, all.map { it.first }.toSet().size)
    }

    @Test fun britishEnglishHasTheEnglishModelAndTheOthersTheirOwn() {
        assertEquals("ggml-small.en.bin", CaptionModel.packFor("en").parts[0].name)
        assertEquals(487_614_201L, CaptionModel.packFor("en").parts[0].bytes)
        listOf("fr", "auto").forEach { assertEquals("ggml-small.bin", CaptionModel.packFor(it).parts[0].name) }
        assertEquals(487_601_967L, CaptionModel.other.parts[0].bytes)
        assertEquals("Not enough room: 490 MB is needed", CaptionModel.noRoom())
    }

    @Test fun underFourGigabytesMayBeSlow() {
        assertTrue(CaptionModel.slow(2_900_000_000))
        // what a 4 GB phone says of itself
        assertFalse(CaptionModel.slow(3_800_000_000))
        assertFalse(CaptionModel.slow(0))
    }
}
