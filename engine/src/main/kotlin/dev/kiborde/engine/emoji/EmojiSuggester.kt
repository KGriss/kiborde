package dev.kiborde.engine.emoji

import dev.kiborde.engine.text.CharFolding

/**
 * Suggests one or two emoji for a word: a small curated French table first (the obvious
 * choice for frequent words), then the keyword index of [EmojiData] when available. A word that
 * says nothing in French is looked up in English, the same way.
 */
internal class EmojiSuggester(private val data: EmojiData?) {

    /** Emoji for [word], best first, at most [max]; [english] tells whether it may be an English word. */
    fun suggest(word: String, max: Int = 2, english: Boolean = true): List<String> {
        val skeleton = CharFolding.skeleton(word)
        if (word.length < 2 || skeleton in SMALL_WORDS) return emptyList()
        // The obvious English emoji before a distant French one ("dog" is a keyword of the hot dog).
        val curated = CURATED[skeleton] ?: CURATED_ENGLISH[skeleton].takeIf { english }
        val french = drawable(curated.orEmpty() + data?.lookup(word).orEmpty(), max)
        if (french.isNotEmpty() || !english || skeleton in SMALL_ENGLISH_WORDS) return french
        return drawable(data?.lookupEnglish(word).orEmpty(), max)
    }

    private fun drawable(emojis: List<String>, max: Int): List<String> =
        emojis.asSequence().distinct().filter { data?.canDraw?.invoke(it) != false }.take(max).toList()

    private companion object {
        /** Words of every sentence, that are the keyword of an emoji by accident ("de" is also a dice). */
        val SMALL_WORDS: Set<String> = (
            "je tu il elle on nous vous ils elles moi toi lui eux me te se le la les un une des de du au aux ce ca ces cet cette mon ton son ma ta " +
                "sa mes tes ses notre votre nos vos leur leurs et ou ni mais donc or car que qui dont si ne pas plus moins tres peu trop encore " +
                "meme tous tout toute toutes a en y dans sur sous vers par pour avec sans contre entre des chez ici la voila est es suis ai as ont " +
                "sont fait faire dire deux trois fois ans autour cote sens part air sort oh ah bas haut droit dessus derriere"
            ).split(' ').toSet()

        /** The same in English ("no" is also a sign, "well" a fountain). */
        val SMALL_ENGLISH_WORDS: Set<String> = (
            "the is it its of be are was were am im an as at by do did does done for from get got go going gone has have had he her here him his how " +
                "if in into just know like look made make me mean more most my no not now of off on one only or other our out over people right said " +
                "say see she so some such take tell than that their them then there these they thing think this those three through to too two under " +
                "up us use very want way we well were what when where which who whole why will with would you your can come could day first four five " +
                "last long little next new old big place put side small still thought turn uh until wait while down everyone open ready"
            ).split(' ').toSet()

        /** Where the first emoji of the index is not the obvious one. */
        val CURATED_ENGLISH: Map<String, List<String>> = mapOf(
            "dog" to listOf("🐶", "🐕"), "cat" to listOf("🐱", "🐈"), "heart" to listOf("❤️"), "happy" to listOf("😊"),
            "sad" to listOf("😢"), "angry" to listOf("😡"), "cry" to listOf("😭"), "crying" to listOf("😭"),
            "fire" to listOf("🔥"), "party" to listOf("🎉", "🥳"), "birthday" to listOf("🎂", "🎉"), "house" to listOf("🏠"),
            "home" to listOf("🏠"), "sun" to listOf("☀️"), "moon" to listOf("🌙"), "star" to listOf("⭐"),
            "rain" to listOf("🌧️"), "snow" to listOf("❄️"), "beach" to listOf("🏖️"), "cake" to listOf("🍰", "🎂"),
            "beer" to listOf("🍺", "🍻"), "food" to listOf("🍽️", "😋"), "sleep" to listOf("😴"), "tired" to listOf("😴", "😩"),
            "sick" to listOf("🤒", "🤢"), "good" to listOf("👍"), "bad" to listOf("👎"), "nice" to listOf("👍"),
            "great" to listOf("👍", "🤩"), "sorry" to listOf("🙏", "😔"), "please" to listOf("🙏"), "night" to listOf("🌙"),
            "morning" to listOf("☀️"), "work" to listOf("💼"), "school" to listOf("🏫"), "money" to listOf("💰", "🤑"),
            "music" to listOf("🎵"), "phone" to listOf("📱"), "book" to listOf("📖"), "girl" to listOf("👧"),
            "boy" to listOf("👦"), "man" to listOf("👨"), "king" to listOf("👑", "🤴"), "queen" to listOf("👑", "👸"),
            "kiss" to listOf("😘", "💋"), "laugh" to listOf("😂"), "funny" to listOf("😂"), "scared" to listOf("😱"),
            "win" to listOf("🏆"), "strong" to listOf("💪"), "eyes" to listOf("👀"), "hand" to listOf("✋"),
            "football" to listOf("🏈", "⚽"), "plane" to listOf("✈️"), "flower" to listOf("🌸"), "duck" to listOf("🦆"),
            "river" to listOf("🏞️"), "gift" to listOf("🎁"), "christmas" to listOf("🎄", "🎅"), "congrats" to listOf("🎉", "👏"),
            "yes" to listOf("👍"), "water" to listOf("💧"), "time" to listOf("⏰"), "friends" to listOf("👭", "👬"),
            "luck" to listOf("🍀", "🤞"), "sleepy" to listOf("😴"), "bread" to listOf("🍞"), "mother" to listOf("👩"),
            "father" to listOf("👨"), "hot" to listOf("🥵", "🔥"), "cold" to listOf("🥶"), "summer" to listOf("☀️", "🏖️"),
            "winter" to listOf("❄️", "⛄"),
        )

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
