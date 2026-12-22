package dev.kiborde.engine.correction

/** Missing apostrophes, once the next word leaves no doubt: "ces pas moi" -> "c'est", "il ma dit" -> "m'a". */
internal object ContractionRule {

    fun correct(before: List<String>, w: String, next: String): String? {
        val p1 = FrenchRules.token(before, 0)
        return when (w) {
            "ces" -> "c'est".takeIf { FrenchRules.isClauseStart(p1) && next in AFTER_CEST && next != "trop" } // "ces trop longues années"
            "ses" -> "c'est".takeIf { FrenchRules.isClauseStart(p1) && next in AFTER_CEST && next != "pas" } // "ses pas"
            "tes" -> "t'es".takeIf { FrenchRules.isClauseStart(p1) && next in AFTER_TES }
            "tas" -> "t'as".takeIf { FrenchRules.isClauseStart(p1) && (next in AFTER_TAS || FrenchRules.isParticiple(next)) }
            "la" -> "l'a".takeIf { FrenchRules.endsWithHeOrShe(before) && FrenchRules.isParticiple(next) }
            "les" -> "l'ai".takeIf { p1 == "je" && FrenchRules.isParticiple(next) }
            "ma" -> if (p1 == "tu") "m'as" else "m'a".takeIf { FrenchRules.endsWithHeOrShe(before) }
            "ta" -> "t'a".takeIf { FrenchRules.endsWithHeOrShe(before) }
            else -> null
        }
    }

    private val AFTER_CEST = setOf(
        "pas", "moi", "toi", "lui", "nous", "vous", "eux", "quoi", "qui", "un", "une", "le", "mon", "ton", "ma", "ta", "sa", "ça", "trop",
        "bon", "bien", "vrai", "pour", "quand", "comment", "où", "parce", "juste", "mort", "clair", "grave", "chiant", "cool", "ouf",
    )
    private val AFTER_TES = setOf(
        "pas", "où", "ou", "en", "chez", "dans", "un", "une", "trop", "qui", "au", "à", "déjà", "toujours", "vraiment", "sûr", "sûre", "le", "la", "là",
    )
    private val AFTER_TAS = setOf("pas", "fait", "dit", "un", "une", "des", "le", "la", "les", "quoi", "déjà", "jamais", "rien", "raison", "tout", "trop", "bien", "qu'")
}
