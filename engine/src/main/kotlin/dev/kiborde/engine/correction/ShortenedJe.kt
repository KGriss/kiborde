package dev.kiborde.engine.correction

import dev.kiborde.engine.text.CharFolding

/** "je" reduced to its consonant, as in chats: alone ("jcherche") or with a pronoun ("jten", "jlai", "jtappelle"). */
internal object ShortenedJe {

    private val VERBS = words(
        "pense pensais demande passe cherche laisse parle sens joue reviens repars rigole perds gagne gère gere galère galere garde kiffe " +
            "bois lis dirai verrai vois voyais viendrai tiens tombe tourne travaille taf taffe vai vé verrais ferais suppose reste mets " +
            "prenais rappelle ramène ramene récupère recupere réponds reponds rends raconte signe termine",
    )
    private val AFTER_PRONOUN = words(
        "ai avais aurai aurais aime aimais aimerais adore adorais appelle appelais appellerai envoie envoies enverrai écoute ecoute entends " +
            "attends attend attendais expliquerai explique invite aide embrasse emmène emmene emmerde étais etais imagine en",
    )
    private val OTHERS = words("jlui jleur jvous jnous jsais jattend tfaçon tfacon kom")

    private val FORMS: Set<String> =
        VERBS.mapTo(HashSet()) { "j$it" } + AFTER_PRONOUN.flatMap { verb -> listOf("t", "l", "m", "n").map { "j$it$verb" } } + OTHERS

    /** True when [typed] is meant as it is, not a slip. */
    fun isMeant(typed: String): Boolean = CharFolding.lower(typed) in FORMS

    private fun words(list: String): List<String> = list.split(' ')
}
