package dev.kiborde.engine.benchmark

import dev.kiborde.engine.correction.FrenchRules
import dev.kiborde.engine.dict.Dictionary
import java.io.File

/**
 * Where the rules of [FrenchRules] would change real texts: arguments are the French dictionary and
 * tokenized corpora (`build-data/work/fr/<source>/tok/<n>.tok`). Every change of a correct text is a false one.
 */
object RuleAudit {
    @JvmStatic
    fun main(args: Array<String>) {
        val dictionary = Dictionary.load(File(args[0]))
        val known = { w: String -> dictionary.contains(w) }
        val hits = HashMap<String, MutableList<String>>()
        var words = 0L
        for (file in args.drop(1)) File(file).forEachLine { line ->
            val t = line.split(' ').filter { it.isNotEmpty() }
            for (i in t.indices) {
                if (t[i].startsWith("<")) continue
                words++
                val before = t.subList(maxOf(0, i - 6), i)
                fun hit(form: String) {
                    hits.getOrPut("${t[i].lowercase()} -> $form") { ArrayList() } += t.subList(maxOf(0, i - 4), minOf(t.size, i + 4)).joinToString(" ")
                }
                FrenchRules.onWord(before, t[i], known)?.let(::hit)
                if (i + 1 < t.size) FrenchRules.onNextWord(before, t[i], t[i + 1])?.let(::hit)
            }
        }
        println("$words words, ${hits.values.sumOf { it.size }} changes")
        for ((rule, examples) in hits.entries.sortedByDescending { it.value.size }) {
            println("%5d  %s   e.g. %s".format(examples.size, rule, examples.shuffled(java.util.Random(1)).take(3).joinToString("  |  ")))
        }
    }
}
