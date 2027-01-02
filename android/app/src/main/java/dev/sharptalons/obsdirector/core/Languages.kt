package dev.sharptalons.obsdirector.core

import java.text.Normalizer

/** The languages second captions can be in, and every file each direction downloads (res: translate/). */
object Languages {
    data class Language(val code: String, val name: String, val own: String)
    /** one file of one direction: [bytes] and [sha256] of the download, the rest of it unpacked */
    data class File(val direction: String, val role: String, val bytes: Long, val sha256: String, val unpacked: Long, val unpackedSha256: String, val url: String) {
        /** the name it has on this phone, unpacked */
        val name: String get() = url.substringAfterLast('/').removeSuffix(".gz")
    }

    private val rightToLeft = setOf("ar", "fa", "he", "ur", "ug")
    private val unspaced = setOf("zh", "zh_hant", "ja", "th", "yue")

    fun isRightToLeft(code: String) = code in rightToLeft
    /** written without spaces between words */
    fun isUnspaced(code: String) = code in unspaced

    private fun table(name: String): List<List<String>> =
        Languages::class.java.getResourceAsStream("/translate/$name")!!.bufferedReader().useLines { lines ->
            lines.drop(1).filter { it.isNotBlank() }.map { it.split('\t') }.toList()
        }

    private val files: Map<String, List<File>> by lazy {
        table("downloads.tsv").map { File(it[0], it[1], it[2].toLong(), it[3], it[4].toLong(), it[5], it[6]) }.groupBy { it.direction }
    }
    private val names: Map<String, Language> by lazy { table("languages.tsv").associate { it[0] to Language(it[0], it[1], it[2]) } }

    /** for tests: a few small made-up files in place of the real ones */
    internal var forTests: Map<String, List<File>>? = null

    fun files(direction: String): List<File> = (forTests ?: files)[direction].orEmpty()
    fun has(direction: String) = direction in (forTests ?: files)
    fun of(code: String): Language? = names[code]
    fun name(code: String): String = if (code == "en") "English" else names[code]?.name ?: CaptionSettings.nameOf(code)

    /** the languages captions can be translated into (English aside: it is only for captions in another), A to Z */
    val targets: List<Language> get() = if (forTests == null) every else withEnglishInto()
    private val every: List<Language> by lazy { withEnglishInto() }
    private fun withEnglishInto() = names.values.filter { has("en-${it.code}") }.sortedBy { it.name }

    /** the code the downloads have for captions written in [code] (what the listener calls it) */
    fun sourceCode(code: String): String = when (code) {
        "nn", "nb" -> "no"
        "hr", "bs", "sr" -> "hbs"
        "iw" -> "he"
        "yue" -> "zh"
        else -> code
    }

    /** the directions needed to translate captions written in [source] into [target]; null: it can't be done */
    fun directions(source: String, target: String): List<String>? {
        val from = sourceCode(source)
        if (from == target || (from == "en" && target == "en")) return null
        val need = listOfNotNull("$from-en".takeIf { from != "en" }, "en-$target".takeIf { target != "en" })
        return need.takeIf { it.all(::has) }
    }

    /** lower case with no accents, for searching */
    fun plain(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }
        .lowercase().replace('ł', 'l').replace('ø', 'o').replace('đ', 'd').replace('ı', 'i')

    /** those of [list] whose English or own name has [query] in it */
    fun search(list: List<Language>, query: String): List<Language> {
        val q = plain(query.trim())
        // (accents go from Latin letters; other scripts' marks are letters of the word, so their own names are matched as typed too)
        return if (q.isEmpty()) list else list.filter { plain(it.name).contains(q) || plain(it.own).contains(q) }
    }

    const val NOT_YET = "Swahili, Yoruba, Igbo, Hausa and Twi aren't available yet."
}
