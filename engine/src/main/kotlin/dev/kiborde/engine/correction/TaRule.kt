package dev.kiborde.engine.correction

import dev.kiborde.engine.text.CharFolding

/** "ta vu" -> "t'as vu", "ta pas" -> "t'as pas". */
internal object TaRule {

    fun correct(before: List<String>, word: String, next: String): String? =
        "t'as".takeIf { CharFolding.lower(word) == "ta" && FrenchRules.isClauseStart(FrenchRules.token(before, 0)) && CharFolding.lower(next) in AFTER_TA }

    /** Never after the possessive: no feminine noun, nor an adjective before one ("ta trop grande maison"). */
    private val AFTER_TA = setOf(
        "pas", "vu", "eu", "lu", "su", "pris", "mis", "fait", "dit", "reçu", "perdu", "compris", "entendu", "répondu", "fini", "dormi", "mangé",
        "trouvé", "oublié", "regardé", "acheté", "essayé", "envoyé", "raté", "un", "une", "des", "le", "la", "les", "quoi", "déjà", "jamais", "rien",
    )
}
