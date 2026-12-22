package dev.kiborde.engine.correction

/** "il c'est trompé" -> "il s'est trompé", once the participle leaves no doubt. */
internal object ReflexiveRule {
    /** [word], followed by [next], is the "est" of such a "c'est" ([before] ends with "il", "c'"). */
    fun applies(before: List<String>, word: String, next: String): Boolean =
        word.equals("est", ignoreCase = true) && FrenchRules.token(before, 0) == "c'" &&
            FrenchRules.endsWithHeOrShe(before.dropLast(1)) && FrenchRules.isParticiple(next.lowercase())
}
