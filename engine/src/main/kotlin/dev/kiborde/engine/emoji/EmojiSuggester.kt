package dev.kiborde.engine.emoji

import dev.kiborde.engine.text.CharFolding

/**
 * Suggests one or two emoji for a word: a small curated French table first (the obvious
 * choice for frequent words), then the keyword index of [EmojiData] when available.
 */
internal class EmojiSuggester(private val data: EmojiData?) {

    /** Emoji for [word], best first, at most [max]. */
    fun suggest(word: String, max: Int = 2): List<String> {
        if (word.length < 2 || CharFolding.skeleton(word) in SMALL_WORDS) return emptyList()
        val curated = CURATED[CharFolding.skeleton(word)]
        val fromData = data?.lookup(word).orEmpty()
        if (curated == null && fromData.isEmpty()) return emptyList()
        val out = ArrayList<String>(max)
        for (e in curated.orEmpty() + fromData) {
            if (out.size == max) break
            if (e !in out && data?.canDraw?.invoke(e) != false) out += e
        }
        return out
    }

    private companion object {
        /** Words of every sentence, that are the keyword of an emoji by accident ("de" is also a dice). */
        val SMALL_WORDS: Set<String> = (
            "je tu il elle on nous vous ils elles moi toi lui eux me te se le la les un une des de du au aux ce ca ces cet cette mon ton son ma ta " +
                "sa mes tes ses notre votre nos vos leur leurs et ou ni mais donc or car que qui dont si ne pas plus moins tres peu trop encore " +
                "meme tous tout toute toutes a en y dans sur sous vers par pour avec sans contre entre des chez ici la voila est es suis ai as ont " +
                "sont fait faire dire deux trois fois ans autour cote sens part air sort oh ah bas haut droit dessus derriere"
            ).split(' ').toSet()

        /** Keyword skeleton ([CharFolding.skeleton]) -> emoji, best first. */
        val CURATED: Map<String, List<String>> = mapOf(
            "merci" to listOf("🙏"), "pardon" to listOf("🙏"), "thanks" to listOf("🙏"),
            "chat" to listOf("🐱"), "chien" to listOf("🐶"), "amour" to listOf("❤️", "😍"),
            "coeur" to listOf("❤️"), "love" to listOf("❤️"), "aime" to listOf("❤️"), "jtm" to listOf("❤️"),
            "mdr" to listOf("😂", "🤣"), "ptdr" to listOf("🤣", "😂"), "lol" to listOf("😂"), "haha" to listOf("😂"),
            "rire" to listOf("😂"), "bravo" to listOf("👏"), "felicitations" to listOf("👏", "🎉"),
            "bisous" to listOf("😘"), "bisou" to listOf("😘"), "triste" to listOf("😢"), "pleure" to listOf("😭"),
            "pleurer" to listOf("😭"), "content" to listOf("😊"), "contente" to listOf("😊"), "heureux" to listOf("😊"),
            "heureuse" to listOf("😊"), "ok" to listOf("👌", "👍"), "oui" to listOf("👍"), "super" to listOf("👍"),
            "parfait" to listOf("👌"), "top" to listOf("🔥", "👌"), "feu" to listOf("🔥"), "cool" to listOf("😎"),
            "genial" to listOf("🤩"), "coucou" to listOf("👋"), "salut" to listOf("👋"), "hello" to listOf("👋"),
            "soleil" to listOf("☀️"), "pluie" to listOf("🌧️"), "neige" to listOf("❄️"), "nuit" to listOf("🌙"),
            "lune" to listOf("🌙"), "etoile" to listOf("⭐"), "fete" to listOf("🎉"), "anniversaire" to listOf("🎂", "🎉"),
            "anniv" to listOf("🎂"), "cadeau" to listOf("🎁"), "noel" to listOf("🎄"), "biere" to listOf("🍺"),
            "vin" to listOf("🍷"), "cafe" to listOf("☕"), "pizza" to listOf("🍕"), "gateau" to listOf("🍰"),
            "faim" to listOf("😋"), "miam" to listOf("😋"), "dodo" to listOf("😴"), "dormir" to listOf("😴"),
            "fatigue" to listOf("😴", "😩"), "malade" to listOf("🤒"), "colere" to listOf("😡"), "enerve" to listOf("😡"),
            "peur" to listOf("😱"), "wow" to listOf("😮"), "ouf" to listOf("😅"), "desole" to listOf("😔"),
            "mort" to listOf("💀"), "fleur" to listOf("🌸"), "argent" to listOf("💰"), "musique" to listOf("🎵"),
            "voiture" to listOf("🚗"), "maison" to listOf("🏠"), "travail" to listOf("💼"), "foot" to listOf("⚽"),
            "sport" to listOf("💪"), "bebe" to listOf("👶"), "vacances" to listOf("🏖️"), "plage" to listOf("🏖️"),
            "avion" to listOf("✈️"), "train" to listOf("🚆"), "chaud" to listOf("🥵"), "froid" to listOf("🥶"),
            "france" to listOf("🇫🇷"), "bonjour" to listOf("👋"), "bisoux" to listOf("😘"),
        )
    }
}
