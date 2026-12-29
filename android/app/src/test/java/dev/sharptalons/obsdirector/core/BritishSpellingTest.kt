package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Test

class BritishSpellingTest {
    private fun spelt(text: String) = BritishSpelling.words(text.split(' ').mapIndexed { i, w -> CaptionWord(w, i * 100L, i * 100L + 90, 0.7f) })
        .joinToString(" ") { it.text }

    /** american to british, one sentence each way */
    private val pairs = listOf(
        "color colors colored coloring colorful" to "colour colours coloured colouring colourful",
        "honor favor favorite neighbor neighbors neighborhood savior labor" to
            "honour favour favourite neighbour neighbours neighbourhood saviour labour",
        "behavior flavor harbor humor rumor armor endeavor odor splendor unfavorable" to
            "behaviour flavour harbour humour rumour armour endeavour odour splendour unfavourable",
        "center centers centered theater liter fiber somber meager maneuver" to
            "centre centres centred theatre litre fibre sombre meagre manoeuvre",
        "realize realized realizing realization organize organization recognize apologize baptized emphasize analyze paralyzed" to
            "realise realised realising realisation organise organisation recognise apologise baptised emphasise analyse paralysed",
        "fulfill fulfillment enroll enrollment skillful installment" to "fulfil fulfilment enrol enrolment skilful instalment",
        "traveled traveling traveler canceled counselor counseling worshiped worshiping worshiper marvelous jewelry modeling" to
            "travelled travelling traveller cancelled counsellor counselling worshipped worshipping worshipper marvellous jewellery modelling",
        "gray catalog defense offense skeptical mom mom's pajamas program programs plow mold aging math" to
            "grey catalogue defence offence sceptical mum mum's pyjamas programme programmes plough mould ageing maths",
    )

    @Test fun americanBecomesBritishAndBritishStays() {
        for ((us, uk) in pairs) {
            assertEquals(uk, spelt(us))
            assertEquals(uk, spelt(uk))
        }
    }

    @Test fun whatMayBeRightAsItIsStays() {
        val same = "programmed programming practice license meter check story tire draft prize size capsize seize humorous honorary " +
            "laborious vigorous defensive fulfilled enrolled colorado doorman water wiser rise advise exercise"
        assertEquals(same, spelt(same))
    }

    @Test fun capitalsAndPunctuationAreKept() {
        assertEquals("Colour, \"honour\" (favour)? Neighbour! Grey-haired", spelt("Color, \"honor\" (favor)? Neighbor! Gray-haired"))
        assertEquals("THE neighbour's harbour-side.", spelt("THE neighbor's harbor-side."))
        assertEquals("Grey skies. Grey again", spelt("Gray skies. Gray again"))
    }

    @Test fun aCapitalInTheMiddleOfASentenceIsAName() {
        assertEquals("we met Mr. Gray at the Kennedy Center today", spelt("we met Mr. Gray at the Kennedy Center today"))
        assertEquals("our Saviour and the Saviour's love", spelt("our Savior and the Savior's love"))
        // the sentence before may be in the line before
        assertEquals("Gray", BritishSpelling.words(listOf(CaptionWord("Gray", 0, 1)), "Mister").single().text)
        assertEquals("Grey", BritishSpelling.words(listOf(CaptionWord("Gray", 0, 1)), "done.").single().text)
    }

    @Test fun aComputersProgramStaysAsHeard() {
        for (same in listOf("the computer program crashed", "a program computer", "install the program", "open the software program",
            "this app program", "please run the program", "programs installed here")) assertEquals(same, spelt(same))
        assertEquals("today's programme and the TV programme", spelt("today's program and the TV program"))
        assertEquals("we run programmes for children", spelt("we run programs for children"))
    }

    @Test fun aFirstWordThatReadsAsANameStays() {
        for (same in listOf("Gray Smith reads", "Harbor View is open", "Labor Day", "Center Point", "Gray's turn", "Center's doors"))
            assertEquals(same, spelt(same))
        assertEquals("Grey skies", spelt("Gray skies"))
        assertEquals("Labour, Mary said", spelt("Labor, Mary said"))
        // only those four
        assertEquals("Colour Sunday", spelt("Color Sunday"))
    }

    @Test fun onlyTheWordsAreChanged() {
        val word = CaptionWord("color", 120, 480, 0.3f)
        assertEquals(word.copy(text = "colour"), BritishSpelling.words(listOf(word)).single())
    }
}
