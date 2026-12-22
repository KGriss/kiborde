package dev.kiborde.engine.correction

/** Participles and infinitives: "vous avez finit" -> "fini", "j'ai manger" -> "mangé", "je vais allé" -> "aller". */
internal object ParticipleRule {

    fun correct(before: List<String>, w: String, isWord: (String) -> Boolean): String? {
        val p1 = FrenchRules.token(before, 0)
        val p2 = FrenchRules.token(before, 1)
        if (p1 in AVOIR || p1 in FrenchRules.ETRE || p1 in ADVERBS && (p2 in AVOIR || p2 in FrenchRules.ETRE)) {
            PARTICIPLES[w]?.let { return it }
        }
        if (p1 in AVOIR_SURE && w.length >= 5 && w.endsWith("er") && w !in NOUNS_IN_ER) {
            (w.dropLast(2) + "é").takeIf(isWord)?.let { return it }
        }
        if (p1 in BEFORE_INFINITIVE && w.length >= 4 && w !in WORDS_IN_EZ) {
            val ending = INFINITIVE_LOOKALIKES.firstOrNull { w.endsWith(it) } ?: return null
            return (w.dropLast(ending.length) + "er").takeIf(isWord)
        }
        return null
    }

    private val AVOIR = setOf(
        "ai", "as", "a", "avons", "avez", "ont", "avais", "avait", "avions", "aviez", "avaient", "aurai", "auras", "aura", "aurons",
        "aurez", "auront", "aurais", "aurait", "aurions", "auriez", "auraient", "ayant", "avoir", "aie", "ait",
    )
    /** Without "a", which may be "à" typed without its accent ("rien a manger"), and the nouns "avoir", "as", "avions". */
    private val AVOIR_SURE = AVOIR - setOf("a", "as", "avoir", "avions")
    private val ADVERBS = setOf("pas", "déjà", "bien", "enfin", "jamais", "tous", "tout", "toujours", "vraiment", "presque", "rien", "mal")
    private val PARTICIPLES = FrenchRules.table(
        "finit>fini partit>parti choisit>choisi réussit>réussi sortit>sorti dormit>dormi servit>servi sentit>senti grandit>grandi " +
            "réfléchit>réfléchi oublit>oublié ralentit>ralenti réagit>réagi guérit>guéri punit>puni vieillit>vieilli " +
            "mit>mis prit>pris apprit>appris comprit>compris promit>promis permit>permis put>pu eut>eu perdut>perdu vendut>vendu " +
            "reçut>reçu crut>cru dut>dû voulut>voulu courut>couru fais>fait dis>dit écris>écrit appri>appris compri>compris",
    )
    /** Nouns that follow "avoir" without an article. */
    private val NOUNS_IN_ER = setOf("dîner", "diner", "déjeuner", "souper", "goûter")

    private val BEFORE_INFINITIVE = setOf(
        "vais", "vas", "va", "allons", "allez", "vont", "allais", "allait", "allaient", "peux", "peut", "pouvez", "pouvons", "peuvent",
        "dois", "doit", "devez", "devons", "doivent", "faut", "faudrait", "faudra", "pourrais", "pourrait", "devrais", "devrait",
    )
    private val WORDS_IN_EZ = setOf("chez", "assez", "allez", "venez", "tenez", "voyez")
    private val INFINITIVE_LOOKALIKES = listOf("ées", "és", "ée", "é", "ez")
}
