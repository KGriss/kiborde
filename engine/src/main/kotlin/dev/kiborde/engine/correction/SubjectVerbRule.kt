package dev.kiborde.engine.correction

/** Irregular verbs after their subject: "tu a" -> "as", "je peut" -> "peux", "il fais" -> "fait". */
internal object SubjectVerbRule {

    /** The form of an irregular verb that goes with its subject: "tu a" -> "as", "tu m'a" -> "m'as". */
    fun correct(before: List<String>, w: String): String? {
        // The subject may be separated from the verb by "ne" and pronouns ("tu ne le fait pas").
        var i = 0
        while (i < MAX_CLITICS && FrenchRules.token(before, i) in CLITICS) i++
        val subject = FrenchRules.token(before, i) ?: return null
        val table = VERB_FORMS[subject] ?: return null
        val form = table[w] ?: return null
        val previous = FrenchRules.token(before, i + 1)
        if (subject in DISJUNCTIVE && previous in FrenchRules.PREPOSITIONS) return null // "avec elle vas-y"
        if (subject == "tu" && (previous in FrenchRules.ETRE || previous in INVERTED)) return null // "il s'est tu", "veux tu"
        if (subject in DEMONSTRATIVES && !FrenchRules.isClauseStart(previous)) return null
        return form
    }

    private const val MAX_CLITICS = 3
    private val CLITICS = setOf("ne", "n'", "me", "m'", "te", "t'", "le", "la", "les", "l'", "lui", "leur", "y", "en")

    private const val SINGULAR_12 =
        "avait>avais était>étais allait>allais faisait>faisais voulait>voulais pouvait>pouvais savait>savais devait>devais " +
            "serait>serais aurait>aurais pourrait>pourrais devrait>devrais voudrait>voudrais ferait>ferais irait>irais " +
            "peut>peux veut>veux fait>fais sait>sais doit>dois vient>viens prend>prends met>mets voit>vois croit>crois dit>dis "
    private const val SINGULAR_3 =
        "avais>avait étais>était allais>allait faisais>faisait voulais>voulait pouvais>pouvait savais>savait devais>devait " +
            "serais>serait aurais>aurait pourrais>pourrait devrais>devrait voudrais>voudrait ferais>ferait irais>irait " +
            "peux>peut veux>veut fais>fait sais>sait dois>doit viens>vient prends>prend mets>met vois>voit crois>croit dis>dit " +
            "vas>va es>est as>a seras>sera auras>aura feras>fera iras>ira pourras>pourra "
    private const val PLURAL_3 = "on>ont son>sont veule>veulent peuve>peuvent doive>doivent vienne>viennent prenne>prennent " +
        "puisse>puissent soit>soient aille>aillent fasse>fassent "

    private val VERB_FORMS: Map<String, Map<String, String>> = buildMap {
        put("tu", FrenchRules.table("$SINGULAR_12 a>as va>vas est>es sera>seras aura>auras fera>feras ira>iras pourra>pourras voudra>voudras " +
            "vien>viens vienne>viennes puisse>puisses fasse>fasses aille>ailles soit>sois prenne>prennes"))
        put("je", FrenchRules.table("$SINGULAR_12 va>vais vien>viens sera>serai aura>aurai fera>ferai ira>irai pourra>pourrai"))
        put("j'", FrenchRules.table("avait>avais était>étais allait>allais aurait>aurais irait>irais aura>aurai ira>irai a>ai est>ai es>ai"))
        for (s in listOf("il", "elle", "on")) put(s, FrenchRules.table("$SINGULAR_3 peu>peut fo>faut vien>vient"))
        for (s in listOf("ça", "cela")) put(s, FrenchRules.table("vas>va fais>fait peux>peut dois>doit dis>dit mets>met viens>vient vaux>vaut"))
        for (s in listOf("ils", "elles")) put(s, FrenchRules.table(PLURAL_3))
        put("vous", FrenchRules.table("ête>êtes faite>faites dite>dites"))
        put("nous", FrenchRules.table("somme>sommes"))
    }
    private val DISJUNCTIVE = setOf("elle", "elles", "nous", "vous")
    private val DEMONSTRATIVES = setOf("ça", "cela")
    private val INVERTED = setOf("peux", "veux", "vas", "sais", "fais", "dis", "vois", "crois", "dois", "viens", "as", "aimes", "penses")
}
