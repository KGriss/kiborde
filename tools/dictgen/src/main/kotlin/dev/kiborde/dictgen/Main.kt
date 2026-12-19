package dev.kiborde.dictgen

import dev.kiborde.engine.dict.Dictionary
import dev.kiborde.engine.dict.builder.BuildOptions
import dev.kiborde.engine.dict.builder.DictionaryBuilder
import dev.kiborde.engine.dict.builder.Smoothing
import dev.kiborde.engine.dict.builder.TsvNgramSource
import java.io.File
import kotlin.system.exitProcess

private const val USAGE = """Usage: dictgen --lang <code> --in <dir> --out <file.kdict> [options]

Reads unigrams.tsv, bigrams.tsv, trigrams.tsv from <dir> and writes a .kdict dictionary.

Options:
  --max-words N             vocabulary size cap (default 250000)
  --min-word-count N        min count of a word flagged L/P/S (default 2)
  --min-unflagged-count N   min count of a word without flags (default 20)
  --min-bigram N            min bigram count (default 2)
  --min-trigram N           min trigram count (default 2)
  --max-bigrams N           bigram cap, weighted-difference pruning (default 2000000)
  --max-trigrams N          trigram cap (default 1500000)
  --smoothing ad|sb         absolute discounting (default) or stupid back-off
  --discounts d1,d2,d3      fixed discounts for counts 1, 2, 3+ (default: estimated)
  --description TEXT        metadata stored in the header
  --eval FILE               report perplexity on held-out sentences (one per line)
"""

fun main(args: Array<String>) {
    val opts = parseArgs(args)
    val lang = opts["lang"] ?: fail("missing --lang")
    val inDir = File(opts["in"] ?: fail("missing --in"))
    val out = File(opts["out"] ?: fail("missing --out"))
    val defaults = BuildOptions(language = lang)
    val options = BuildOptions(
        language = lang,
        maxWords = opts["max-words"]?.toInt() ?: defaults.maxWords,
        minWordCount = opts["min-word-count"]?.toLong() ?: defaults.minWordCount,
        minUnflaggedWordCount = opts["min-unflagged-count"]?.toLong() ?: defaults.minUnflaggedWordCount,
        minBigramCount = opts["min-bigram"]?.toInt() ?: defaults.minBigramCount,
        minTrigramCount = opts["min-trigram"]?.toInt() ?: defaults.minTrigramCount,
        maxBigrams = opts["max-bigrams"]?.toInt() ?: defaults.maxBigrams,
        maxTrigrams = opts["max-trigrams"]?.toInt() ?: defaults.maxTrigrams,
        smoothing = when (opts["smoothing"] ?: "ad") {
            "ad" -> Smoothing.ABSOLUTE_DISCOUNTING
            "sb" -> Smoothing.STUPID_BACKOFF
            else -> fail("unknown smoothing ${opts["smoothing"]}")
        },
        discounts = opts["discounts"]?.split(',')?.map { it.toDouble() }?.toDoubleArray()?.also {
            if (it.size != 3) fail("--discounts needs 3 values")
        },
        description = opts["description"] ?: "",
    )
    val t0 = System.nanoTime()
    val dict = DictionaryBuilder(options) { println("  $it") }.build(TsvNgramSource(inDir))
    val tBuild = (System.nanoTime() - t0) / 1e9
    out.absoluteFile.parentFile.mkdirs()
    val tmp = File(out.path + ".tmp")
    tmp.outputStream().buffered(1 shl 16).use { dict.writeTo(it) }
    if (!tmp.renameTo(out)) { out.delete(); check(tmp.renameTo(out)) { "cannot write $out" } }
    println("built ${out.path}: ${"%.1f".format(out.length() / 1e6)} MB in ${"%.1f".format(tBuild)} s")
    println("  ${dict.info.wordCount} words, ${dict.info.bigramCount} bigrams, ${dict.info.trigramCount} trigrams")

    // Sanity check: reload with checksum verification and time it.
    val t1 = System.nanoTime()
    val reloaded = Dictionary.load(out, verifyChecksum = true)
    println("  reload + verify: ${(System.nanoTime() - t1) / 1_000_000} ms")
    opts["eval"]?.let { Perplexity.report(reloaded, File(it)) }
}

private fun parseArgs(args: Array<String>): Map<String, String> {
    if (args.isEmpty() || "--help" in args) { println(USAGE); exitProcess(0) }
    val out = HashMap<String, String>()
    var i = 0
    while (i < args.size) {
        val a = args[i]
        if (!a.startsWith("--") || i + 1 >= args.size) fail("bad argument: $a")
        out[a.removePrefix("--")] = args[i + 1]
        i += 2
    }
    return out
}

private fun fail(msg: String): Nothing {
    System.err.println("dictgen: $msg\n\n$USAGE")
    exitProcess(2)
}
