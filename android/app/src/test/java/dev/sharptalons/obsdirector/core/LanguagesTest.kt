package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagesTest {
    private fun found(q: String) = Languages.search(Languages.targets, q).map { it.code }

    @Test fun theListHasNorwegianOnceAndBothChineses() {
        val codes = Languages.targets.map { it.code }
        assertTrue("no" in codes && "nb" !in codes && "zh" in codes && "zh_hant" in codes && "hbs" !in codes && "en" !in codes)
        assertEquals(Languages.targets.map { it.name }.sorted(), Languages.targets.map { it.name })
        assertTrue(listOf("ar", "fa", "he", "ur", "ug").all(Languages::isRightToLeft))
    }

    @Test fun searchFindsEnglishAndOwnNamesWithoutAccents() {
        assertEquals(listOf("fr"), found("french"))
        assertEquals(listOf("fr"), found("francais"))
        assertEquals(listOf("es"), found("ESPAN"))
        assertEquals(listOf("vi"), found("tieng viet"))
        assertEquals(listOf("ar"), found("العربية"))
        assertEquals(emptyList<String>(), found("klingon"))
    }

    @Test fun everyDirectionHasItsFiles() {
        Languages.targets.forEach { l ->
            val files = Languages.files("en-${l.code}")
            assertTrue(l.code, files.map { it.role }.containsAll(listOf("lexicalShortlist", "model")) && files.size in 3..4)
            assertTrue(files.all { it.url.startsWith("https://") && it.sha256.length == 64 && it.unpackedSha256.length == 64 })
        }
    }

    @Test fun onlyWhatIsNeededIsDownloaded() {
        assertEquals(listOf("en-fr"), Languages.directions("en", "fr"))
        assertEquals(listOf("fr-en", "en-pl"), Languages.directions("fr", "pl"))
        assertEquals(listOf("fr-en"), Languages.directions("fr", "en"))
        assertEquals(listOf("hbs-en", "en-de"), Languages.directions("hr", "de"))
        assertNull(Languages.directions("en", "en"))
        assertNull(Languages.directions("fr", "fr"))
        // nothing translates from Azerbaijani
        assertNull(Languages.directions("az", "fr"))
        assertEquals(listOf("en-pl"), LanguageStore.toFetch("pl", "en"))
        assertEquals(listOf("en-pl", "fr-en"), LanguageStore.toFetch("pl", "fr"))
        assertEquals(listOf("en-pl"), LanguageStore.toFetch("pl", "auto"))
        assertEquals(listOf("en-fr"), LanguageStore.toFetch("fr", "fr"))
    }
}
