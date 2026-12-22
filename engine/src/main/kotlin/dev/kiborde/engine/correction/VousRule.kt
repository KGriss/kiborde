package dev.kiborde.engine.correction

import dev.kiborde.engine.text.CharFolding

/** "vous passé" -> "vous passez". */
internal object VousRule {

    fun correct(before: List<String>, word: String, isWord: (String) -> Boolean): String? {
        val w = CharFolding.lower(word)
        if (FrenchRules.token(before, 0) != "vous" || !FrenchRules.isClauseStart(FrenchRules.token(before, 1))) return null
        if (w.length < 5 || !w.endsWith('é') || w in STATES) return null
        return (w.dropLast(1) + "ez").takeIf(isWord)
    }

    /** "vous fatigué ?", without its verb. */
    private val STATES = setOf("fatigué", "désolé", "marié", "blessé", "énervé", "allié")
}
