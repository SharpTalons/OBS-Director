package dev.sharptalons.obsdirector.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** From stored captions through the real translator ([TranslateNative], a build for this computer) to French and Arabic. */
class TranslatePathTest {
    @get:Rule val tmp = TemporaryFolder()

    /** the library built for this computer and a folder with en-fr and en-ar in it, when the run has them */
    private val built = System.getProperty("obsd.test.translate.lib").orEmpty().let { File(it) }.takeIf { it.isFile }
    private val models = System.getProperty("obsd.test.translate.models").orEmpty().let { File(it) }.takeIf { it.isDirectory }

    @Before fun fresh() {
        TranslateNative.forget()
        CaptionStore.forget()
        CaptionStore.load(tmp.newFolder("captions"))
        ClipStore.init(tmp.newFolder("files"))
        ClipStore.startSession("s1")
        ClipStore.addClip("s1", Clip("c1", 0, 60_000, createdAt = 2_000))
        Translator.forget()
        Translator.settleMs = 0
    }

    @After fun leave() {
        Translator.forget()
        SafeWrite.flush()
        CaptionStore.forget()
        TranslateNative.forget()
        System.clearProperty("obsd.translate.lib")
    }

    private fun line(id: String, from: Long, text: String) = CaptionLine(id, from, from + 1900,
        text.split(' ').mapIndexed { i, w -> CaptionWord(w, from + i * 100, from + i * 100 + 90) })

    @Test fun aSentenceOverTwoLinesComesBackInFrenchAndArabic() {
        assumeTrue("no translator built for this computer, or no models", built != null && models != null)
        System.setProperty("obsd.translate.lib", built!!.path)
        TranslateNative.forget()
        LanguageStore.forTests(models!!, null)
        var c = Captions("c1", "en", 0, 60_000, listOf(line("a", 0, "If this is your first time here,"), line("b", 2000, "please stay behind after we close."),
            line("c", 5000, "God bless you.")))
        listOf("fr", "ar").forEach { c = CaptionTracks.add(c, it) }
        CaptionStore.save(c)
        Translator.pass({ CaptionNow() }) {}
        val got = CaptionStore.of("c1")!!
        for (lang in listOf("fr", "ar")) {
            val rows = CaptionTracks.rows(got, lang, got.lines)
            assertTrue("$lang: every line has words", rows.size == 3 && rows.all { !it.line?.text.isNullOrBlank() })
            println("$lang: ${rows.map { it.line!!.text }}")
        }
        val french = CaptionTracks.track(got, "fr")!!.lines.map { it.text }
        assertTrue(french.toString(), french[0].contains("première") || french[0].contains("fois"))
        assertTrue(french.toString(), french[1].contains("rest", ignoreCase = true))
        assertTrue(CaptionTracks.track(got, "ar")!!.lines.all { l -> l.text.any { it in '\u0600'..'\u06FF' } })
        assertEquals(emptyMap<Pair<String, String>, Translator.Status>(), Translator.now.value)
    }

    @Test fun wordsAreMatchedToTheSourceAlsoThroughEnglish() {
        assumeTrue("no translator built for this computer, or no models", built != null && models != null)
        System.setProperty("obsd.translate.lib", built!!.path)
        TranslateNative.forget()
        fun check(first: String, second: String, text: String): String {
            val handle = TranslateNative.open(File(models, first).path, if (second.isEmpty()) "" else File(models, second).path)
            assertTrue(handle != 0L)
            try {
                val got = TranslateNative.translate(handle, text)!!
                assertTrue("$first $second: no word matching", got.align.size > 3)
                // the last words go with words far into the source: the matching is real, not all the first word
                assertTrue(got.align.toString(), got.align.last().second > text.length / 2)
                assertTrue(got.align.all { it.first < got.text.toByteArray().size && it.second < text.toByteArray().size })
                return got.text
            } finally {
                TranslateNative.close(handle)
            }
        }
        check("en-fr", "", "If this is your first time here, please stay behind after we close.")
        val arabic = check("fr-en", "en-ar", "Si c'est votre première visite, restez avec nous après la fin.")
        println("fr to ar: $arabic")
        assertTrue(arabic.any { it in '\u0600'..'\u06FF' })
    }

    @Test fun aDamagedModelIsNoCrash() {
        assumeTrue("no translator built for this computer", built != null)
        System.setProperty("obsd.translate.lib", built!!.path)
        TranslateNative.forget()
        val dir = tmp.newFolder("bad")
        listOf("model.x.bin", "lex.x.bin", "vocab.x.spm").forEach { File(dir, it).writeText("not a model") }
        assertEquals(0L, TranslateNative.open(dir.path, ""))
        assertTrue("the engine says why, for the log", TranslateNative.why().isNotEmpty())
        assertEquals(0L, TranslateNative.open(tmp.root.path + "/nowhere", ""))
    }
}
