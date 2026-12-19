package dev.kiborde.engine

import dev.kiborde.engine.testutil.MiniCorpus
import dev.kiborde.engine.testutil.Typing
import dev.kiborde.engine.text.Tokenizer
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Must-pass French behaviour on the real dictionary (`app/src/main/assets/dict/fr.kdict`),
 * typed at key centres on AZERTY. Skipped when the dictionary has not been generated.
 */
@RunWith(Parameterized::class)
class FrenchMustPassTest(private val case: Case) {

    sealed class Case(val label: String) {
        override fun toString() = label

        /** [typed] after [before] is autocorrected to [expected]. */
        class Auto(val before: String, val typed: String, val expected: String, val caps: CapsMode = CapsMode.NONE) :
            Case("auto  '$before' [$typed] -> $expected")

        /** [typed] after [before] is left alone. */
        class Keep(val before: String, val typed: String, val caps: CapsMode = CapsMode.NONE) :
            Case("keep  '$before' [$typed]")

        /** [expected] is in the first three word suggestions, without being forced. */
        class Offers(val before: String, val typed: String, val expected: String) :
            Case("offer '$before' [$typed] -> $expected")

        /** One of [expected] is in the first three predictions after [before]. */
        class Predicts(val before: String, vararg val expected: String) : Case("pred  '$before' -> ${expected.joinToString("|")}")

        /** The abbreviation [typed] offers [expansion] and is never autocorrected. */
        class Shortcut(val typed: String, val expansion: String) : Case("short [$typed] -> $expansion")

        /** Once [next] follows, [word] after [before] is revised to [expected] (null: kept). */
        class Revise(val before: String, val word: String, val next: String, val expected: String?) :
            Case("revise '$before' [$word] $next -> ${expected ?: "kept"}")

        /** [emoji] is offered for [typed] (or for the last word when [typed] is empty). */
        class Emoji(val before: String, val typed: String, val emoji: String) : Case("emoji '$before' [$typed] -> $emoji")
    }

    @Test
    fun run() {
        val engine = ENGINE
        assumeTrue("fr.kdict not generated", engine != null)
        engine!!
        when (val c = case) {
            is Case.Auto -> {
                val r = engine.suggest(Typing.request(c.before, c.typed, c.caps))
                assertEquals(c.expected, r.autoCorrection?.text, describe(r))
            }
            is Case.Keep -> {
                val r = engine.suggest(Typing.request(c.before, c.typed, c.caps))
                assertNull(r.autoCorrection, describe(r))
            }
            is Case.Offers -> {
                val r = engine.suggest(Typing.request(c.before, c.typed))
                val words = r.suggestions.filter { it.kind != SuggestionKind.EMOJI }.take(3).map { it.text.lowercase() }
                assertTrue(c.expected.lowercase() in words, describe(r))
            }
            is Case.Predicts -> {
                val r = engine.suggest(SuggestionRequest(Tokenizer.previousTokens(c.before), TypedWord.EMPTY))
                val words = r.suggestions.filter { it.kind == SuggestionKind.PREDICTION }.take(3).map { it.text }
                assertTrue(c.expected.any { it in words }, describe(r))
            }
            is Case.Shortcut -> {
                val r = engine.suggest(Typing.request("", c.typed))
                assertNull(r.autoCorrection, describe(r))
                assertTrue(r.suggestions.any { it.kind == SuggestionKind.SHORTCUT && it.text == c.expansion }, describe(r))
            }
            is Case.Revise -> {
                val r = engine.reviseWord(RevisionRequest(Tokenizer.previousTokens(c.before), c.word, Tokenizer.segments(c.next).flatten()))
                assertEquals(c.expected, r?.replacement, "$case: got ${r?.replacement} (margin ${r?.margin})")
            }
            is Case.Emoji -> {
                val r = if (c.typed.isEmpty()) engine.suggest(SuggestionRequest(Tokenizer.previousTokens(c.before), TypedWord.EMPTY))
                else engine.suggest(Typing.request(c.before, c.typed))
                assertTrue(r.suggestions.any { it.kind == SuggestionKind.EMOJI && it.text == c.emoji }, describe(r))
            }
        }
    }

    private fun describe(r: SuggestionResult) =
        "$case: auto=${r.autoCorrection?.text} suggestions=${r.suggestions.map { "${it.text}/${it.kind}" }}"

    companion object {
        private val ENGINE: KibordeEngine? by lazy {
            MiniCorpus.realFrench()?.let { dict ->
                KibordeEngine.create(listOf(dict), Files.createTempDirectory("kiborde-mustpass").toFile(), null,
                    EngineConfig(learningEnabled = false)).also { it.setKeyboardGeometry(Typing.AZERTY) }
            }
        }

        private val F = CapsMode.FIRST_LETTER
        private val A = CapsMode.ALL

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Case> = typos + apostrophes + accents + contextAccents + keeps + slang + caps +
            completions + predictions + shortcuts + emoji

        private val typos = listOf(
            Case.Auto("", "bonjoir", "Bonjour", F),
            Case.Auto("je suis", "fatigie", "fatigué"),
            Case.Auto("je", "pensse", "pense"),
            Case.Auto("il fait", "beua", "beau"),
            Case.Auto("à", "demaim", "demain"),
            Case.Auto("je ne sais", "oas", "pas"),
            Case.Auto("c'est", "vraimetn", "vraiment"),
            Case.Auto("tu", "veus", "veux"),
            Case.Auto("on se voit", "demian", "demain"),
            Case.Auto("merci", "beaucoip", "beaucoup"),
            Case.Auto("", "pourqoi", "Pourquoi", F),
            Case.Auto("je vais", "manegr", "manger"),
            Case.Auto("est-ce que tu", "peuc", "peux"),
            Case.Auto("j'ai", "besoim", "besoin"),
            Case.Auto("le", "rendez-voud", "rendez-vous"),
            Case.Auto("je t'", "ainme", "aime"),
            Case.Auto("tu", "pourrias", "pourrais"),
            Case.Auto("c'est", "comemnt", "comment"),
            Case.Auto("il y a", "quelqun", "quelqu'un"),
            Case.Auto("je suis", "contnet", "content"),
            Case.Keep("on", "dirait"),
            Case.Auto("tu as", "raisom", "raison"),
            Case.Auto("à tout à", "l'heurr", "l'heure"),
            Case.Auto("je", "veuxx", "veux"),
            Case.Auto("c'est", "trrs", "très"),
            Case.Auto("la", "maisom", "maison"),
            Case.Auto("le", "travial", "travail"),
            Case.Auto("on", "mamge", "mange"),
            Case.Auto("je t'", "appellr", "appelle"),
            Case.Auto("bonne", "jounée", "journée"),
        )

        private val apostrophes = listOf(
            Case.Auto("", "jai", "J'ai", F),
            Case.Auto("et", "jai", "j'ai"),
            Case.Auto("", "cest", "C'est", F),
            Case.Auto("mais", "cest", "c'est"),
            Case.Auto("je pense", "quil", "qu'il"),
            Case.Auto("", "aujourdhui", "Aujourd'hui", F),
            Case.Auto("c'est", "daccord", "d'accord"),
            Case.Auto("", "cetait", "C'était", F),
            Case.Auto("merci pour ton aide,", "cetait", "c'était"),
            Case.Auto("je sais pas,", "cest", "c'est"),
            Case.Auto("bon,", "jarrive", "j'arrive"),
            Case.Predicts("merci beaucoup,", "c'est", "je", "et", "mais"),
            // Second look once the next word is known.
            Case.Revise("je vais", "mange", "une", "manger"),
            Case.Revise("il a", "mange", "une", "mangé"),
            Case.Revise("je suis", "a", "la", "à"),
            Case.Revise("il", "et", "parti", "est"),
            Case.Revise("ils", "son", "partis", "sont"),
            Case.Revise("je ne sais pas", "ou", "il", "où"),
            Case.Revise("il a", "mangé", "une", null),
            Case.Revise("je pense", "à", "toi", null),
            Case.Revise("tu", "es", "là", null),
            Case.Revise("il", "a", "faim", null),
            Case.Revise("", "Et", "puis", null),
            Case.Auto("je", "nai", "n'ai"),
            Case.Auto("il", "ny", "n'y"),
            Case.Auto("je", "taime", "t'aime"),
            Case.Auto("est-ce", "quon", "qu'on"),
            Case.Auto("je reste", "jusqua", "jusqu'à"),
            Case.Auto("c'est", "lhomme", "l'homme"),
            Case.Auto("tu", "mas", "m'as"),
            Case.Auto("je", "lai", "l'ai"),
            Case.Auto("et", "jen", "j'en"),
            Case.Auto("", "peutetre", "Peut-être", F),
            Case.Auto("", "questce", "Qu'est-ce", F),
            Case.Auto("il", "sest", "s'est"),
        )

        private val accents = listOf(
            Case.Auto("je suis", "tres", "très"),
            Case.Auto("c'est", "deja", "déjà"),
            Case.Auto("un", "garcon", "garçon"),
            Case.Auto("mon", "coeur", "cœur"),
            Case.Auto("ma", "soeur", "sœur"),
            Case.Auto("en", "fevrier", "février"),
            Case.Auto("la", "fenetre", "fenêtre"),
            Case.Auto("j'ai mal à la", "tete", "tête"),
            Case.Auto("il faut", "etre", "être"),
            Case.Auto("après", "ca", "ça"),
            Case.Auto("", "ca", "Ça", F),
            Case.Auto("c'est", "genial", "génial"),
            Case.Auto("le", "probleme", "problème"),
            Case.Auto("une", "idee", "idée"),
            Case.Auto("à", "bientot", "bientôt"),
            Case.Auto("je", "prefere", "préfère"),
            Case.Auto("une", "fete", "fête"),
            Case.Auto("le", "theatre", "théâtre"),
            Case.Auto("un", "eleve", "élève"),
            Case.Auto("la", "foret", "forêt"),
        )

        private val contextAccents = listOf(
            Case.Auto("je vais", "a", "à"),
            Case.Auto("j'ai", "mange", "mangé"),
            Case.Auto("je l'ai", "appele", "appelé"),
            Case.Auto("nous sommes", "alles", "allés"),
            Case.Auto("je suis", "alle", "allé"),
            Case.Auto("il est", "arrive", "arrivé"),
            Case.Offers("tu es", "ou", "où"),
            Case.Auto("s'il te", "plait", "plaît"),
            Case.Auto("j'ai", "ete", "été"),
            Case.Auto("il a", "ete", "été"),
            Case.Keep("il", "a"),
            Case.Keep("il", "mange"),
            Case.Keep("tu", "manges"),
            Case.Keep("du pain", "ou"),
            Case.Keep("je", "sais"),
            Case.Offers("c'est", "a", "à"),
            Case.Offers("", "ou", "où"),
            Case.Offers("il habite", "a", "à"),
        )

        private val keeps = listOf(
            Case.Keep("je", "suis"),
            Case.Keep("ils", "sont"),
            Case.Keep("c'est", "son"),
            Case.Keep("je", "peux"),
            Case.Keep("il", "peut"),
            Case.Keep("ils", "veulent"),
            Case.Keep("c'est", "cool"),
            Case.Keep("ce", "week-end"),
            Case.Keep("le", "meeting"),
            Case.Keep("un", "mail"),
            Case.Keep("un", "ornithorynque"),
            Case.Keep("la", "photosynthèse"),
            Case.Keep("j'ai vu", "Kevin"),
            Case.Keep("avec", "Mathilde"),
            Case.Keep("je vis à", "Marseille"),
            Case.Keep("j'utilise", "Kiborde"),
            Case.Keep("", "2eme"),
            Case.Keep("écris à", "jean@exemple.fr"),
            Case.Keep("", "#paris"),
            Case.Keep("on va au", "McDo"),
            Case.Keep("", "ouiiii"),
            Case.Keep("", "noooon"),
            Case.Keep("", "SNCF", A),
            Case.Keep("la", "cote"),
            Case.Keep("au", "revoir"),
            Case.Keep("", "quand"),
        )

        private val slang = listOf(
            Case.Keep("", "wesh"),
            Case.Keep("c'est", "ouf"),
            Case.Keep("", "mdr"),
            Case.Keep("", "ptdr"),
            Case.Keep("", "jsp"),
            Case.Keep("", "tkt"),
            Case.Keep("c'est", "chelou"),
            Case.Keep("il est", "relou"),
            Case.Keep("j'ai", "kiffé"),
            Case.Keep("", "frérot"),
            Case.Keep("ma", "meuf"),
            Case.Keep("", "wallah"),
            Case.Keep("il est", "vénère"),
            Case.Keep("c'est un", "boloss"),
            Case.Keep("", "lol"),
            Case.Keep("", "ok"),
        )

        private val caps = listOf(
            Case.Auto("je vais à", "paris", "Paris"),
            Case.Auto("j'habite en", "france", "France"),
            Case.Auto("à", "lyon", "Lyon"),
            Case.Auto("", "BONJOIR", "BONJOUR", A),
            Case.Auto("", "Cest", "C'est", F),
            Case.Auto("", "Jai", "J'ai", F),
            Case.Keep("", "Bonjour", F),
            Case.Keep("je parle", "français"),
            Case.Keep("", "lundi"),
        )

        private val completions = listOf(
            Case.Offers("", "bonj", "bonjour"),
            Case.Offers("je suis", "fatig", "fatigué"),
            Case.Offers("à", "demai", "demain"),
            Case.Offers("", "aujour", "aujourd'hui"),
            Case.Offers("merci", "beauc", "beaucoup"),
            Case.Offers("", "pourq", "pourquoi"),
            Case.Offers("je", "voud", "voudrais"),
            Case.Offers("c'est", "magnif", "magnifique"),
            Case.Offers("", "félicit", "félicitations"),
            Case.Offers("bon", "anniv", "anniversaire"),
            Case.Offers("", "malheu", "malheureusement"),
            Case.Offers("", "évidem", "évidemment"),
            Case.Offers("un", "rendez", "rendez-vous"),
            Case.Offers("je ne sais", "p", "pas"),
            Case.Offers("s'il te", "pl", "plaît"),
            Case.Offers("", "felicit", "félicitations"),
        )

        private val predictions = listOf(
            Case.Predicts("merci", "beaucoup"),
            Case.Predicts("bonne", "journée", "nuit"),
            Case.Predicts("s'il te", "plaît"),
            Case.Predicts("il y", "a"),
            Case.Predicts("est-ce", "que"),
            Case.Predicts("tout à", "fait"),
            Case.Predicts("je ne sais", "pas"),
            Case.Predicts("qu'est-ce", "que"),
            Case.Predicts("joyeux", "anniversaire"),
            Case.Predicts("je t'", "aime"),
            // A likely elision comes merged with its successor.
            Case.Predicts("est-ce", "qu'il"),
            Case.Predicts("il faut", "qu'on"),
            Case.Predicts("je pense", "qu'", "qu'il"),
            Case.Predicts("il n'y", "a"),
            Case.Predicts("tout le", "monde"),
            Case.Predicts("je n'ai", "pas"),
            Case.Predicts("je suis", "désolé", "en", "sûr"),
            Case.Predicts("d'", "accord"),
            Case.Predicts("en", "fait"),
        )

        private val shortcuts = listOf(
            Case.Shortcut("pk", "pourquoi"),
            Case.Shortcut("stp", "s'il te plaît"),
            Case.Shortcut("svp", "s'il vous plaît"),
            Case.Shortcut("bcp", "beaucoup"),
            Case.Shortcut("tkt", "t'inquiète"),
            Case.Shortcut("dsl", "désolé"),
            Case.Shortcut("pcq", "parce que"),
            Case.Shortcut("rdv", "rendez-vous"),
            Case.Shortcut("auj", "aujourd'hui"),
            Case.Shortcut("mtn", "maintenant"),
            Case.Shortcut("qqn", "quelqu'un"),
            Case.Shortcut("qqch", "quelque chose"),
            Case.Shortcut("slt", "salut"),
            Case.Shortcut("jsp", "je sais pas"),
            Case.Shortcut("tjrs", "toujours"),
        )

        private val emoji = listOf(
            Case.Emoji("", "merci", "🙏"),
            Case.Emoji("", "mdr", "😂"),
            Case.Emoji("j'ai un", "chat", "🐱"),
            Case.Emoji("", "bravo", "👏"),
            Case.Emoji("joyeux", "anniversaire", "🎂"),
            Case.Emoji("bisous", "", "😘"),
            Case.Emoji("je t'", "aime", "❤️"),
            Case.Emoji("une", "pizza", "🍕"),
        )
    }
}
