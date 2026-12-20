package dev.kiborde.engine.testutil

import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.dict.builder.BuildOptions
import dev.kiborde.engine.dict.builder.DictionaryBuilder
import dev.kiborde.engine.dict.builder.TextNgramSource
import java.io.File

/** Small synthetic French corpus and dictionaries for fast unit tests. */
object MiniCorpus {

    val FRENCH = """
        Bonjour, comment ça va ? Ça va très bien, merci beaucoup.
        Je suis content de te voir. Je vais à la plage demain. Je vais à la maison.
        Il est déjà parti. Elle est très gentille. C'est vraiment génial.
        J'ai mangé une pomme. J'ai mangé avec mes amis. J'ai été malade.
        Où est-il ? Où est la gare ? Tu veux du thé ou du café ?
        Je pense qu'il est parti. Je pense qu'elle viendra. Il faut qu'il vienne.
        Aujourd'hui il fait beau. Aujourd'hui je travaille. Peut-être demain.
        Je ne sais pas. Je ne veux pas. Je ne peux pas venir.
        Nous sommes à Paris. Il habite à Paris depuis longtemps. Paris est une belle ville.
        Le garçon mange. Le cœur a ses raisons. Mon cœur bat.
        Salut, tu viens ce soir ? Salut à tous. Merci pour tout.
        C'est un problème intéressant. C'est très intéressant. Le problème est réglé.
        Il a mangé. Elle a été très gentille. Il a été malade.
        Je t'aime. Je t'aime beaucoup. Tu me manques.
        On est là. Ils ont fini. On a fini. Ils sont partis. Son chat est noir.
        Ces enfants sont mignons. Ses parents sont là. Mes amis sont venus. Mais pourquoi ?
        Et toi, ça va ? Elle est partie et il est resté. La maison est grande. Là-bas, c'est loin.
        S'il te plaît, viens. S'il vous plaît, asseyez-vous. N'importe quoi.
        Jusqu'à demain. Il parle français. Le français est une belle langue.
        Après le repas, je dors. Il était une fois. C'était bien. Il était là.
        Pierre est venu. La pierre est dure. Je vais bien. Je vais au travail.
        Je suis allé à la plage. Je suis désolé. Je suis là.
    """.trimIndent()

    private var cached: Dictionary? = null

    /** A dictionary built from [FRENCH] (all words kept, no pruning). */
    fun french(): Dictionary = cached ?: DictionaryBuilder(
        BuildOptions(language = "fr", minWordCount = 1, minUnflaggedWordCount = 1, minBigramCount = 1, minTrigramCount = 1),
    ).build(TextNgramSource(FRENCH, mapOf("Paris" to "LP", "Pierre" to "LP"))).also { cached = it }

    /** A new, unshared dictionary built from [FRENCH] (for tests that attach things to it). */
    fun freshFrench(): Dictionary = DictionaryBuilder(
        BuildOptions(language = "fr", minWordCount = 1, minUnflaggedWordCount = 1, minBigramCount = 1, minTrigramCount = 1),
    ).build(TextNgramSource(FRENCH, mapOf("Paris" to "LP", "Pierre" to "LP")))

    /** The real French dictionary if it has been generated, else null (tests are skipped). */
    fun realFrench(): Dictionary? = realDictionary("fr")

    fun realEnglish(): Dictionary? = realDictionary("en")

    private val realCache = HashMap<String, Dictionary?>()

    private fun realDictionary(lang: String): Dictionary? = realCache.getOrPut(lang) {
        val candidates = listOf(File("../app/src/main/assets/dict/$lang.kdict"), File("app/src/main/assets/dict/$lang.kdict"))
        candidates.firstOrNull { it.exists() }?.let { Dictionary.load(it) }
    }
}
