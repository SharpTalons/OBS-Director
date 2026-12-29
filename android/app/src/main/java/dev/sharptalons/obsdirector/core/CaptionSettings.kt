package dev.sharptalons.obsdirector.core

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Whether captions are written for new clips, in which language, and the one download they need. */
object CaptionSettings {
    private val onState = MutableStateFlow(false)
    val on: StateFlow<Boolean> get() = onState
    private val languageState = MutableStateFlow("en")
    val language: StateFlow<String> get() = languageState

    /** when captions were last turned on: only clips made after it are done by themselves */
    @Volatile var onSince = 0L
        private set

    private var store: SharedPreferences? = null

    fun load(context: Context) {
        val s = context.getSharedPreferences("captions", Context.MODE_PRIVATE)
        store = s
        onState.value = s.getBoolean("on", false)
        languageState.value = s.getString("language", "en") ?: "en"
        onSince = s.getLong("onSince", 0L)
    }

    fun set(on: Boolean = this.on.value, language: String = this.language.value, now: Long = System.currentTimeMillis()) {
        if (on && !onState.value) onSince = now
        onState.value = on
        languageState.value = language
        store?.edit { putBoolean("on", on); putString("language", language); putLong("onSince", onSince) }
        CaptionMaker.look()
    }

    /** British English, then these first, then every other language the model knows, by English name. */
    private val common = listOf("es", "fr", "pt", "de", "it", "nl", "pl", "ru", "uk", "ko", "zh", "ja", "tl", "id", "vi",
        "ar", "hi", "sw")
    private val every = ("af:Afrikaans sq:Albanian am:Amharic ar:Arabic hy:Armenian as:Assamese az:Azerbaijani ba:Bashkir " +
        "eu:Basque be:Belarusian bn:Bengali bs:Bosnian br:Breton bg:Bulgarian yue:Cantonese ca:Catalan zh:Chinese hr:Croatian " +
        "cs:Czech da:Danish nl:Dutch en:English et:Estonian fo:Faroese fi:Finnish fr:French gl:Galician ka:Georgian " +
        "de:German el:Greek gu:Gujarati ht:Haitian_Creole ha:Hausa haw:Hawaiian he:Hebrew hi:Hindi hu:Hungarian " +
        "is:Icelandic id:Indonesian it:Italian ja:Japanese jw:Javanese kn:Kannada kk:Kazakh km:Khmer ko:Korean lo:Lao " +
        "la:Latin lv:Latvian ln:Lingala lt:Lithuanian lb:Luxembourgish mk:Macedonian mg:Malagasy ms:Malay ml:Malayalam " +
        "mt:Maltese mi:Maori mr:Marathi mn:Mongolian my:Myanmar ne:Nepali no:Norwegian nn:Nynorsk oc:Occitan ps:Pashto " +
        "fa:Persian pl:Polish pt:Portuguese pa:Punjabi ro:Romanian ru:Russian sa:Sanskrit sr:Serbian sn:Shona sd:Sindhi " +
        "si:Sinhala sk:Slovak sl:Slovenian so:Somali es:Spanish su:Sundanese sw:Swahili sv:Swedish tl:Tagalog tg:Tajik " +
        "ta:Tamil tt:Tatar te:Telugu th:Thai bo:Tibetan tr:Turkish tk:Turkmen uk:Ukrainian ur:Urdu uz:Uzbek vi:Vietnamese " +
        "cy:Welsh yi:Yiddish yo:Yoruba").split(' ').map { it.substringBefore(':') to it.substringAfter(':').replace('_', ' ') }

    private const val BRITISH = "British English"

    /** code to name: British English alone until the other languages are on this phone */
    fun choices(others: Boolean): List<Pair<String, String>> {
        val british = listOf("en" to BRITISH)
        if (!others) return british
        val names = every.toMap()
        return british + common.map { it to names.getValue(it) } + every.filter { it.first !in common && it.first != "en" }.sortedBy { it.second } +
            ("auto" to "Find out by itself")
    }

    val languages: List<Pair<String, String>> get() = choices(CaptionModel.other.now.value.ready)

    fun nameOf(code: String): String = choices(true).firstOrNull { it.first == code }?.second ?: code

    /** the main download: British English */
    fun download(anyNetwork: Boolean = false) = CaptionModel.british.download(anyNetwork)

    fun cancelDownload() = CaptionModel.british.cancel()
}
