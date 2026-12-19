package dev.kiborde.feature.emoji

/**
 * Most used emoji, most popular first (approximation of public usage statistics, plus a few
 * everyday animals and objects). Used to break ties in the search: "pouce" -> 👍 before 🫹.
 * Variation selectors are ignored when matching.
 */
object EmojiPopularity {
    private const val RANKED =
        "😂❤🤣👍😭🙏😘🥰😍😊🎉😁💕🥺😅🔥☺🤦♥🤷🙄😆🤗😉🎂🤔👏🙂😳🥳😎👌💜😔💪✨💖👀😋😏😢👉💗😩💯🌹💞🎈💙😃😡💐😜🙈🤞" +
            "😄🤤🙌🤪❣😀💋💀👇💔😌💓🤩🙃😬😱😴🤭😐🌞😒😇🌸😈🎶✌🎊🥵😞💚☀🖤💰😚👑🎁💥🙋☹😑🥴👈💩✅👋🤝😝🐶🐱" +
            "🐕🐈😻😹🍕🍾🥂🍻☕🎄🌈⚽🏆📷🎵💤🙊🙉👎🤮🤬😤😮😲🥶🤯😪🤒😷🤧🤓🧐😺🐰🦄🐻🐼🦊🐸🐷🌻🌺🍀🌙⭐🌍🚀✈🏠💻📱⏰🎓💡📌"

    private val rank: Map<String, Int> = HashMap<String, Int>().also { map ->
        var i = 0
        var index = 0
        while (i < RANKED.length) {
            val cp = RANKED.codePointAt(i)
            map.putIfAbsent(String(Character.toChars(cp)), index++)
            i += Character.charCount(cp)
        }
    }

    val size: Int get() = rank.size

    /** 0 for the most popular emoji, increasing; null when not in the list. */
    fun rankOf(emoji: String): Int? = rank[emoji.replace(VARIATION_SELECTOR, "")]

    private const val VARIATION_SELECTOR = "️"
}
