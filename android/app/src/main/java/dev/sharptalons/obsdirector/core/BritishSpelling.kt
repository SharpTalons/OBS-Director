package dev.sharptalons.obsdirector.core

/**
 * American spellings the listener may write, turned into British ones, whole words only. A list, not rules: only what is
 * surely American is on it. Left alone as they may be right: program's verb forms (programmed), practice, license,
 * meter, check, story, tire, draft, prize, size, capsize, seize. Only for what was heard, never what a person typed.
 *
 * "program" becomes "programme" (church speech: today's programme, a TV programme), except right before or after a
 * computer word (computer, software, install, app) and in "run the program": reviewed and wanted.
 * A first word that is often a name (Gray, Harbor, Labor, Center) stays as heard when the next word has a capital or
 * the word is possessive.
 */
object BritishSpelling {
    private val list: Map<String, String> = HashMap<String, String>().apply {
        /** [american] and [british] with each of [endings] */
        fun add(american: String, british: String, endings: String = "") {
            put(american, british)
            endings.split(' ').filter { it.isNotEmpty() }.forEach { put(american + it, british + it) }
        }
        fun pairs(text: String) = text.split(' ').filter { it.isNotEmpty() }.forEach { put(it.substringBefore('='), it.substringAfter('=')) }
        fun our(word: String, endings: String = "s") = add(word, word.dropLast(2) + "our", endings)

        // -our (humorous, honorary, laborious, vigorous and the like are right as they are)
        our("color", "s ed ing ful fully less"); our("discolor", "s ed ing"); our("multicolor", "ed"); our("watercolor", "s")
        our("honor", "s ed ing able ably"); our("dishonor", "s ed ing able ably")
        our("favor", "s ed ing able ably ite ites itism"); our("disfavor", ""); our("unfavor", ""); pairs("unfavorable=unfavourable unfavorably=unfavourably")
        our("neighbor", "s ing ly hood hoods"); our("labor", "s ed ing er ers"); our("behavior", "s al"); our("misbehavior", "")
        our("flavor", "s ed ing ful less"); our("harbor", "s ed ing"); our("humor", "s ed ing less"); our("rumor", "s ed")
        our("savior"); our("splendor"); our("valor", ""); our("vapor"); our("ardor", ""); our("armor", "s ed"); our("candor", "")
        our("clamor", "s ed ing"); our("demeanor"); our("misdemeanor"); our("endeavor", "s ed ing"); our("fervor", ""); our("odor", "s less")
        our("rancor", ""); our("rigor"); our("savor", "s ed ing"); our("tumor"); our("vigor", ""); our("parlor"); our("glamor", "")
        our("enamor", "ed"); our("succor", "s ed ing"); our("arbor")
        pairs("savory=savoury unsavory=unsavoury armory=armoury armories=armouries")

        // -re
        fun re(word: String) = add(word, word.dropLast(2) + "re", "s")
        re("center"); re("epicenter"); re("theater"); re("liter"); re("fiber"); re("caliber"); re("specter"); re("saber"); re("luster")
        re("scepter"); re("sepulcher"); re("kilometer"); re("centimeter"); re("millimeter")
        pairs("centered=centred centering=centring centerpiece=centrepiece centerpieces=centrepieces somber=sombre somberly=sombrely " +
            "meager=meagre meagerly=meagrely maneuver=manoeuvre maneuvers=manoeuvres maneuvered=manoeuvred maneuvering=manoeuvring")

        // -ise
        ("real organ reorgan disorgan recogn apolog bapt emphas memor critic summar evangel sympath symbol civil colon author " +
            "character util priorit harmon special general legal modern public scrutin mobil energ familiar minim maxim final item " +
            "agon fertil steril tantal terror patron penal idol immortal jeopard mechan neutral normal personal popular pressur " +
            "revolution satir social stabil standard subsid theor victim visual vocal categor central monopol hypnot fantas econom " +
            "dramat capital catech sermon moral spiritual equal national formal initial local vital optim digit hospital tranquil " +
            "magnet glamor crystall human dehuman ostrac sensit synchron custom rational").split(' ').forEach { stem ->
            listOf("e", "es", "ed", "ing", "er", "ers", "able", "ably").forEach { e ->
                put(stem + "iz" + e, stem + "is" + e)
            }
            put(stem + "ization", stem + "isation"); put(stem + "izations", stem + "isations")
        }
        pairs("unrealized=unrealised unrecognized=unrecognised unrecognizable=unrecognisable unauthorized=unauthorised " +
            "unorganized=unorganised")
        listOf("analy", "paraly", "cataly").forEach { stem ->
            listOf("e", "es", "ed", "ing", "er", "ers").forEach { put("${stem}z$it", "${stem}s$it") }
        }

        // a doubled l
        "travel cancel model label level counsel marvel jewel fuel quarrel signal channel tunnel funnel equal rival shovel chisel pencil towel unravel revel grovel duel dial total panel parcel barrel bevel libel"
            .split(' ').forEach { w -> listOf("ed", "ing").forEach { put(w + it, w + "l" + it) } }
        "travel counsel jewel model level revel libel".split(' ').forEach { w -> add(w + "er", w + "ler", "s") }
        add("counselor", "counsellor", "s")
        pairs("worshiped=worshipped worshiping=worshipping worshiper=worshipper worshipers=worshippers")
        pairs("marvelous=marvellous marvelously=marvellously jewelry=jewellery woolen=woollen woolens=woollens unequaled=unequalled")

        // a single l
        pairs("fulfill=fulfil fulfills=fulfils fulfillment=fulfilment enroll=enrol enrolls=enrols enrollment=enrolment " +
            "enrollments=enrolments instill=instil instills=instils distill=distil distills=distils appall=appal appalls=appals " +
            "enthrall=enthral enthralls=enthrals skillful=skilful skillfully=skilfully willful=wilful willfully=wilfully " +
            "installment=instalment installments=instalments")

        // the rest
        pairs("defense=defence defenses=defences defenseless=defenceless offense=offence offenses=offences pretense=pretence " +
            "pretenses=pretences catalog=catalogue catalogs=catalogues cataloged=catalogued cataloging=cataloguing " +
            "dialog=dialogue dialogs=dialogues monolog=monologue prolog=prologue epilog=epilogue " +
            "gray=grey grays=greys grayer=greyer grayest=greyest grayish=greyish grayed=greyed graying=greying " +
            "skeptic=sceptic skeptics=sceptics skeptical=sceptical skeptically=sceptically skepticism=scepticism " +
            "mom=mum moms=mums mommy=mummy pajamas=pyjamas pajama=pyjama plow=plough plows=ploughs plowed=ploughed plowing=ploughing " +
            "mold=mould molds=moulds molded=moulded molding=moulding moldy=mouldy molt=moult smolder=smoulder smolders=smoulders " +
            "smoldered=smouldered smoldering=smouldering artifact=artefact artifacts=artefacts aluminum=aluminium cozy=cosy " +
            "cozier=cosier coziest=cosiest cozily=cosily coziness=cosiness donut=doughnut donuts=doughnuts aging=ageing math=maths " +
            "ax=axe mustache=moustache mustaches=moustaches sulfur=sulphur omelet=omelette omelets=omelettes airplane=aeroplane " +
            "airplanes=aeroplanes pediatric=paediatric anesthetic=anaesthetic anesthesia=anaesthesia leukemia=leukaemia " +
            "diarrhea=diarrhoea hemorrhage=haemorrhage estrogen=oestrogen anemia=anaemia anemic=anaemic orthopedic=orthopaedic " +
            "program=programme programs=programmes")
    }

    /** a capital in the middle of a sentence is a name, and left; these aren't */
    private val EVEN_CAPITAL = setOf("savior", "saviors")
    private val TITLES = setOf("mr.", "mrs.", "ms.", "dr.", "st.", "vs.", "rev.", "fr.", "jr.", "sr.", "mt.")

    /** One word as heard, its punctuation and capitals kept. [starts]: it begins a sentence. */
    fun word(text: String, starts: Boolean): String {
        val a = text.indexOfFirst { it.isLetter() }
        if (a < 0) return text
        val z = text.indexOfLast { it.isLetter() } + 1
        val core = text.substring(a, z).split('-').joinToString("-") { part(it, starts) }
        return text.substring(0, a) + core + text.substring(z)
    }

    private fun part(text: String, starts: Boolean): String {
        val owned = listOf("'s", "’s", "'S", "’S").firstOrNull { text.endsWith(it) } ?: ""
        val word = text.dropLast(owned.length)
        if (word.isEmpty()) return text
        val low = word.lowercase()
        val british = list[low] ?: return text
        val changed = when {
            word == low -> british
            !starts && low !in EVEN_CAPITAL -> return text
            word == low.replaceFirstChar { it.uppercase() } -> british.replaceFirstChar { it.uppercase() }
            word == low.uppercase() -> british.uppercase()
            else -> return text
        }
        return changed + owned
    }

    private fun ends(word: String) = word.trimEnd('"', '\'', '”', '’', ')').lastOrNull()?.let { it in ".!?…" } == true &&
        word.lowercase() !in TITLES

    private val OFTEN_NAMES = setOf("gray", "harbor", "labor", "center")
    private val COMPUTER = setOf("computer", "computers", "software", "install", "installs", "installed", "installing", "app", "apps")
    private val THE = setOf("a", "an", "the", "this", "that", "my", "your", "our", "its", "his", "her", "their")
    private val RUN = setOf("run", "runs", "ran", "running")

    private fun plain(word: String) = word.lowercase().trim { !it.isLetter() }

    /** Whether words[[i]] is "program" as computers use it. */
    private fun computers(words: List<CaptionWord>, i: Int, before: String?): Boolean {
        val own = plain(words[i].text)
        if (own != "program" && own != "programs") return false
        val back = ((i - 1 downTo 0).map { words[it].text } + listOfNotNull(before)).map(::plain)
        val previous = back.firstOrNull { it !in THE }
        val next = words.getOrNull(i + 1)?.text?.let(::plain)
        return previous in COMPUTER || next in COMPUTER || previous in RUN && back.firstOrNull() == "the"
    }

    /** Whether words[[i]], beginning a sentence, reads as part of a name. */
    private fun named(words: List<CaptionWord>, i: Int): Boolean {
        val text = words[i].text.trimStart { !it.isLetter() }
        if (text.firstOrNull()?.isUpperCase() != true) return false
        val own = plain(text)
        val possessive = own.endsWith("'s") || own.endsWith("’s")
        if (own.removeSuffix("'s").removeSuffix("’s") !in OFTEN_NAMES) return false
        // a capital after a comma or a full stop says nothing about this word
        return possessive || words[i].text.last().isLetter() &&
            words.getOrNull(i + 1)?.text?.trimStart { !it.isLetter() }?.firstOrNull()?.isUpperCase() == true
    }

    /** Heard words in order; [before] is the word said just before them. Times are untouched. */
    fun words(words: List<CaptionWord>, before: String? = null): List<CaptionWord> =
        words.mapIndexed { i, w ->
            val last = if (i == 0) before else words[i - 1].text
            val starts = last == null || ends(last)
            if (computers(words, i, before) || starts && named(words, i)) w else w.copy(text = word(w.text, starts))
        }
}
