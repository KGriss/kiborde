package dev.kiborde.engine

import dev.kiborde.engine.neural.GrammarModel
import dev.kiborde.engine.neural.NeuralLanguageModel
import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.text.Tokenizer
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals

/**
 * Must-pass second looks with the shipped models (`fr.kdict` + `fr.knlm` + `fr.kgrc`): clear
 * grammar mistakes that are fixed once the next word (or the punctuation) is typed, and correct
 * text that must stay as it is. Skipped when the assets are missing.
 */
@RunWith(Parameterized::class)
class FrenchGrammarMustPassTest(private val case: Case) {

    /** Once [next] follows [word] (after [before]), [word] becomes [expected] (null: kept). "." / "," end the sentence / clause. */
    class Case(val before: String, val word: String, val next: String, val expected: String?) {
        override fun toString() = "'$before' [$word] $next -> ${expected ?: "kept"}"
    }

    @Test
    fun run() {
        val engine = ENGINE
        assumeTrue("fr.kdict / fr.knlm / fr.kgrc missing", engine != null)
        val next = when (case.next) {
            "." -> listOf(Tokenizer.SENTENCE_START)
            "," -> listOf(Tokenizer.CLAUSE_START)
            else -> Tokenizer.segments(case.next).flatten()
        }
        val r = engine!!.reviseWord(RevisionRequest(Tokenizer.previousTokens(case.before), case.word, next))
        assertEquals(case.expected, r?.replacement, "$case: got ${r?.replacement} (margin ${r?.margin})")
    }

    companion object {
        private val ENGINE: KibordeEngine? by lazy {
            val dir = listOf(File("../app/src/main/assets/dict"), File("app/src/main/assets/dict")).firstOrNull { File(it, "fr.kgrc").isFile }
                ?: return@lazy null
            // A dictionary of its own: the shared one (MiniCorpus) stays without models.
            val dict = Dictionary.load(File(dir, "fr.kdict"))
            dict.attachNeuralModel(NeuralLanguageModel.load(File(dir, "fr.knlm")))
            dict.attachGrammarModel(GrammarModel.load(File(dir, "fr.kgrc")))
            KibordeEngine.create(listOf(dict), Files.createTempDirectory("kiborde-grammar").toFile(), null, EngineConfig(learningEnabled = false))
        }

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> = fixes + keeps

        private val fixes = listOf(
            // Agreement: number and gender.
            Case("elles sont", "parti", ".", "parties"),
            Case("elles sont", "arrivé", "hier", "arrivées"),
            Case("les filles sont", "venu", ".", "venues"),
            Case("les", "enfant", "jouent", "enfants"),
            Case("les", "beau", "jours", "beaux"),
            Case("un", "nouveau", "ami", "nouvel"),
            Case("elles sont", "parti", "hier", "parties"),
            Case("j'ai acheté des", "chose", "pour", "choses"),
            Case("les", "petit", "chats", "petits"),
            Case("il y a", "quelque", "jours", "quelques"),
            Case("ils ont perdu", "leur", "clés", "leurs"),
            // Conjugation: person and tense.
            Case("ils", "mange", "une", "mangent"),
            Case("je", "mangeait", "une", "mangeais"),
            Case("je ne", "sait", "pas", "sais"),
            Case("il", "fais", "beau", "fait"),
            Case("tu", "peu", "venir", "peux"),
            // Homophones.
            Case("je ne sais pas", "ou", "il", "où"),
            Case("il", "ce", "lave", "se"),
            Case("ils", "on", "mangé", "ont"),
            Case("il", "peu", "venir", "peut"),
            // The original set, still fixed.
            Case("je vais", "mange", "une", "manger"),
            Case("il a", "mange", "une", "mangé"),
            Case("je suis", "a", "la", "à"),
            Case("il", "et", "parti", "est"),
        )

        private val keeps = listOf(
            Case("je suis", "parti", ".", null),
            Case("il est", "parti", "hier", null),
            Case("les", "clientes", "sont", null),
            Case("il", "mange", "une", null),
            Case("je", "mange", "une", null),
            Case("tu", "manges", "une", null),
            Case("il a", "mangé", "une", null),
            Case("j'ai", "mangé", ".", null),
            Case("la", "chose", "est", null),
            Case("un", "petit", "chat", null),
            Case("elle est", "petite", ".", null),
            Case("je ne sais pas", "où", "il", null),
            Case("je", "leur", "ai", null),
            Case("ils", "ont", "mangé", null),
            Case("c'est", "vrai", ".", null),
            Case("c'est", "comme", "ça", null),
            Case("le", "temps", "passe", null),
            Case("je pense", "à", "toi", null),
            Case("tu", "es", "là", null),
            Case("il", "a", "faim", null),
            Case("", "Et", "puis", null),
            Case("merci", "beaucoup", ".", null),
            Case("je t'aime", "aussi", ".", null),
            Case("on se voit", "demain", ".", null),
        )
    }
}
