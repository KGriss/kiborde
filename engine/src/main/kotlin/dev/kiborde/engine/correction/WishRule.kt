package dev.kiborde.engine.correction

/** Wishes: "bonne anniversaire" -> "bon", "bonne vacances" -> "bonnes", "bon année" -> "bonne". */
internal object WishRule {

    fun correct(w: String, next: String): String? {
        if (w !in GOOD) return null
        val form = when (next) {
            in MASCULINE -> "bon"
            in FEMININE -> "bonne"
            in FEMININE_PLURAL -> "bonnes"
            else -> return null
        }
        // "de très bonnes soirée": the noun is the one that lacks its "s".
        return form.takeIf { it != w && (w != "bonnes" || form == "bon") }
    }

    private val GOOD = setOf("bon", "bonne", "bons", "bonnes")
    private val MASCULINE = setOf("anniversaire", "anniv", "appétit", "courage", "rétablissement", "voyage", "week-end", "weekend", "dimanche", "réveillon")
    private val FEMININE = setOf("année", "soirée", "journée", "nuit", "chance", "matinée", "santé", "continuation")
    private val FEMININE_PLURAL = setOf("vacances")
}
