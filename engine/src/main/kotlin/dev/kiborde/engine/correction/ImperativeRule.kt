package dev.kiborde.engine.correction

import dev.kiborde.engine.text.Tokenizer

/** Orders given to a friend: "attend moi" -> "attends", "envoi moi" -> "envoie", "donnes moi" -> "donne". */
internal object ImperativeRule {

    /** Only at the start of a clause: elsewhere "dit moi" may have a subject. */
    fun correct(before: List<String>, w: String, next: String): String? {
        val previous = FrenchRules.token(before, 0)
        if (previous != null && !Tokenizer.isBoundary(previous) && previous !in BEFORE_AN_ORDER) return null
        return when (next) {
            "moi" -> ORDERS[w]
            "toi" -> ORDERS_TO_ONESELF[w]
            else -> null
        }
    }

    private val BEFORE_AN_ORDER = setOf(
        "mais", "et", "donc", "alors", "non", "oui", "ouais", "nan", "bah", "ben", "bon", "allez", "aller", "stp", "svp", "sinon", "ah", "oh",
        "wsh", "wesh", "frère", "mec", "ok", "mdr", "ptdr", "tkt", "vas-y", "viens", "juste", "surtout", "puis", "hé", "eh",
    )
    private val ORDERS = FrenchRules.table(
        "attend>attends répond>réponds prend>prends rend>rends vend>vends défend>défends apprend>apprends comprend>comprends " +
            "dit>dis redit>redis fait>fais refait>refais met>mets remet>remets promet>promets permet>permets lit>lis écrit>écris " +
            "décrit>décris suit>suis sert>sers sort>sors croit>crois traduit>traduis conduit>conduis tient>tiens " +
            "envoi>envoie appel>appelle rappel>rappelle réveil>réveille conseil>conseille " +
            "donnes>donne laisses>laisse écoutes>écoute regardes>regarde envoies>envoie appelles>appelle rappelles>rappelle " +
            "aides>aide montres>montre passes>passe racontes>raconte expliques>explique parles>parle ramènes>ramène gardes>garde " +
            "trouves>trouve excuses>excuse pardonnes>pardonne embrasses>embrasse réveilles>réveille lâches>lâche",
    )
    private val ORDERS_TO_ONESELF = FrenchRules.table(
        "met>mets remet>remets dit>dis fait>fais rend>rends détend>détends tait>tais souvient>souviens assied>assieds assoit>assois tient>tiens " +
            "sert>sers rappel>rappelle rappelles>rappelle réveil>réveille réveilles>réveille dépêches>dépêche calmes>calme amuses>amuse " +
            "reposes>repose lèves>lève occupes>occupe débrouilles>débrouille inquiètes>inquiète imagines>imagine",
    )
}
