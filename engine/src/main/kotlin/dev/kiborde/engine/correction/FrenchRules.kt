package dev.kiborde.engine.correction

import dev.kiborde.engine.text.CharFolding
import dev.kiborde.engine.text.Tokenizer

/**
 * French mistakes that need no probability: the words around them leave no other reading ("tu a",
 * "vous avez finit", "ces pas moi"). They are frequent in messages, and the statistical models miss
 * them because both words are common, or because the corpora contain the same mistakes.
 *
 * A rule only belongs here when it (almost) never changes a correct text: checked on subtitles,
 * Tatoeba and press by `RuleAudit`. Everything less certain is left to [Reviser].
 */
internal object FrenchRules {

    /**
     * Correction (lower case) of [word], just typed after [before] (tokens, last one nearest), or
     * null. [isWord] tells whether the dictionary has a lower-case form.
     */
    fun onWord(before: List<String>, word: String, isWord: (String) -> Boolean): String? {
        val w = CharFolding.lower(word)
        if (before.isEmpty() || Tokenizer.isBoundary(before.last())) return null
        // The verb after its subject: "tu a", "je peut".
        SubjectVerbRule.correct(before, w)?.let { return it }
        // After an auxiliary or a modal verb: "vous avez finit", "je vais allé".
        ParticipleRule.correct(before, w, isWord)?.let { return it }
        // After "vous": "vous passé".
        VousRule.correct(before, w, isWord)?.let { return it }
        // Spelling: "au travaille", "le language".
        SpellingRule.correct(before, w)?.let { return it }
        return null
    }

    /** Correction (lower case) of [word] now that [next] follows it, or null. */
    fun onNextWord(before: List<String>, word: String, next: String): String? {
        val w = CharFolding.lower(word)
        val n = CharFolding.lower(next)
        // Orders: "attend moi", "envoi moi".
        ImperativeRule.correct(before, w, n)?.let { return it }
        // Missing apostrophes: "ces pas moi", "il ma dit".
        ContractionRule.correct(before, w, n)?.let { return it }
        // "t'as" without its apostrophe: "ta vu", "ta pas".
        TaRule.correct(before, w, n)?.let { return it }
        // Wishes: "bonne anniversaire", "bonne vacances".
        WishRule.correct(w, n)?.let { return it }
        return null
    }

    // ---- For the rules ---------------------------------------------------------------------------

    /** The token [fromEnd] places before the last one of [before], in lower case. */
    fun token(before: List<String>, fromEnd: Int): String? = before.getOrNull(before.size - 1 - fromEnd)?.let(CharFolding::lower)

    /** [before] ends with "il", "elle" or "on" as a subject, not after a preposition ("avec elle"). */
    fun endsWithHeOrShe(before: List<String>): Boolean {
        val p1 = token(before, 0)
        return p1 == "il" || p1 == "on" || p1 == "elle" && token(before, 1) !in PREPOSITIONS
    }

    /** Start of a sentence or clause. */
    fun isClauseStart(previous: String?): Boolean = previous == null || Tokenizer.isBoundary(previous) || previous in CLAUSE_OPENERS

    /** A form that can only be a past participle ("mangé", "vu"), not a verb or a noun as well ("fait"). */
    fun isParticiple(w: String): Boolean = w in SURE_PARTICIPLES || w.length >= 4 && (w.endsWith('é') || w.endsWith("és") || w.endsWith("ée"))

    /** "a>as va>vas": a table of corrections. */
    fun table(list: String): Map<String, String> =
        list.trim().split(Regex("\\s+")).associate { it.substringBefore('>') to it.substringAfter('>') }

    val PREPOSITIONS = setOf(
        "avec", "pour", "sans", "chez", "de", "d'", "à", "sur", "par", "contre", "comme", "et", "ou", "entre", "vers", "que", "qu'",
        "devant", "derrière", "après", "avant", "sous", "dans", "en", "selon", "envers", "malgré", "sauf", "près", "autour", "c'est", "est",
    )
    val ETRE = setOf(
        "suis", "es", "est", "sommes", "êtes", "sont", "étais", "était", "étions", "étiez", "étaient", "être", "été", "serai", "seras",
        "sera", "serons", "serez", "seront", "serais", "serait", "seriez", "seraient",
    )
    private val CLAUSE_OPENERS = setOf(
        "mais", "et", "que", "qu'", "si", "quand", "comme", "car", "donc", "bah", "ben", "non", "oui", "ouais", "nan", "euh", "alors",
        "puis", "parce", "puisque", "puisqu'", "là", "sinon", "mdr", "ptdr", "lol", "bon", "ah", "oh", "wsh", "wesh", "frère", "mec",
    )
    private val SURE_PARTICIPLES = setOf(
        "vu", "vus", "vue", "vues", "eu", "pris", "mis", "lu", "su", "perdu", "vendu", "reçu", "voulu", "pu", "dû", "cru", "entendu", "attendu",
        "répondu", "rendu", "connu", "tenu", "venu", "battu", "mordu", "appris", "compris", "promis", "permis", "ouvert", "offert", "découvert",
    )
}
