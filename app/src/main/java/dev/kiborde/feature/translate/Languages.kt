package dev.kiborde.feature.translate

/** A language offered in the translator. [code] is an ISO 639-1 code; [AUTO] means "detect". */
data class Language(val code: String, val name: String) {
    companion object {
        const val AUTO = "auto"
    }
}

object Languages {
    val AUTO = Language(Language.AUTO, "Détecter")

    /** Target/source languages, most useful ones first (French speakers). */
    val all: List<Language> = listOf(
        Language("fr", "Français"),
        Language("en", "Anglais"),
        Language("es", "Espagnol"),
        Language("de", "Allemand"),
        Language("it", "Italien"),
        Language("pt", "Portugais"),
        Language("nl", "Néerlandais"),
        Language("ar", "Arabe"),
        Language("zh", "Chinois"),
        Language("ja", "Japonais"),
        Language("ko", "Coréen"),
        Language("ru", "Russe"),
        Language("pl", "Polonais"),
        Language("tr", "Turc"),
        Language("uk", "Ukrainien"),
        Language("sv", "Suédois"),
        Language("da", "Danois"),
        Language("fi", "Finnois"),
        Language("no", "Norvégien"),
        Language("el", "Grec"),
        Language("ro", "Roumain"),
        Language("cs", "Tchèque"),
        Language("hu", "Hongrois"),
        Language("he", "Hébreu"),
        Language("hi", "Hindi"),
        Language("vi", "Vietnamien"),
        Language("id", "Indonésien"),
        Language("th", "Thaï"),
        Language("ca", "Catalan"),
    )

    private val byCode = (all + AUTO).associateBy { it.code }

    fun byCode(code: String): Language = byCode[code] ?: Language(code, code.uppercase())

    fun name(code: String): String = byCode(code).name

    fun isValidTarget(code: String) = all.any { it.code == code }
}
