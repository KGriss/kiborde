package dev.kiborde.engine.correction

/** Spellings that only the word before gives away: "au travaille" -> "travail", "le language" -> "langage". */
internal object SpellingRule {

    fun correct(before: List<String>, w: String): String? {
        val previous = FrenchRules.token(before, 0)
        if (w == "travaille" && previous in WORK_DETERMINERS) return "travail"
        return if (previous in DETERMINERS) ENGLISH_SPELLINGS[w] else null
    }

    private val DETERMINERS = setOf(
        "le", "la", "les", "un", "une", "des", "de", "du", "d'", "l'", "mon", "ton", "son", "ma", "ta", "sa", "mes", "tes", "ses", "notre", "votre",
        "leur", "nos", "vos", "leurs", "ce", "cet", "cette", "ces", "au", "aux", "en", "quel", "quelle", "bon", "bonne", "petit", "petite",
    )
    private val WORK_DETERMINERS = setOf("au", "du", "mon", "ton", "son", "un", "ce", "bon", "notre", "votre")
    /** French words written the English way, which the English dictionary then takes for good ones. */
    private val ENGLISH_SPELLINGS = FrenchRules.table(
        "language>langage languages>langages connection>connexion connections>connexions traffic>trafic example>exemple examples>exemples " +
            "adress>adresse address>adresse addresses>adresses apartment>appartement apartments>appartements " +
            "comfort>confort rhythm>rythme enemy>ennemi marriage>mariage development>développement government>gouvernement " +
            "literature>littérature baggage>bagage baggages>bagages",
    )
}
