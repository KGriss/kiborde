package dev.kiborde.engine.dict

import dev.kiborde.engine.lm.NgramModel
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * `.kdict` binary format (little-endian):
 *
 * ```
 * magic "KDCT" | u32 version
 * header: language, build time, description, word / node / bigram / trigram-context / trigram counts
 * sections (u32 tag, u32 element count, payload; int arrays start with a width byte, 3 or 4), in this order:
 *   vocabulary: flags[V], case exceptions (ids, texts)
 *   trie: nodeChar[N], nodeEnd[N], wordLo[N+1], nodeMaxProb[N]
 *   unigrams: code[V], codebook; back-off α(v): code[V+1], codebook
 *   bigrams: rowStart[V+2], word[B], code[B], codebook
 *   trigrams: contextBigram[C], backoff[C], codebook, rowStart[C+1], word[T], code[T], codebook
 * u32 CRC32 of all previous bytes
 * ```
 * Bump [VERSION] on any incompatible change.
 */
internal object DictionaryFormat {
    const val MAGIC = 0x5443444B // "KDCT" read as little-endian int
    const val VERSION = 2

    private const val T_FLAGS = 0x10
    private const val T_EXC_IDS = 0x11
    private const val T_EXC_TEXT = 0x12
    private const val T_EXC_OFFSETS = 0x13
    private const val T_NODE_CHAR = 0x20
    private const val T_NODE_END = 0x21
    private const val T_WORD_LO = 0x22
    private const val T_NODE_MAX = 0x23
    private const val T_UNI = 0x30
    private const val T_UNI_BOOK = 0x31
    private const val T_UNI_BO = 0x32
    private const val T_UNI_BO_BOOK = 0x33
    private const val T_BI_START = 0x40
    private const val T_BI_WORD = 0x41
    private const val T_BI_PROB = 0x42
    private const val T_BI_BOOK = 0x43
    private const val T_TRI_CTX = 0x50
    private const val T_TRI_BO = 0x51
    private const val T_TRI_BO_BOOK = 0x52
    private const val T_TRI_START = 0x53
    private const val T_TRI_WORD = 0x54
    private const val T_TRI_PROB = 0x55
    private const val T_TRI_BOOK = 0x56

    fun write(d: Dictionary, out: OutputStream) {
        val o = BinaryOutput(out)
        val lm = d.lm
        val trie = d.trie
        val v = d.vocab
        o.int(MAGIC)
        o.int(VERSION)
        o.string(d.info.language)
        o.long(d.info.buildTimeMillis)
        o.string(d.info.description)
        o.int(v.size)
        o.int(trie.nodeCount)
        o.int(lm.bigramCount)
        o.int(lm.triCtx.size)
        o.int(lm.trigramCount)

        o.section(T_FLAGS, v.flags)
        o.section(T_EXC_IDS, v.exceptionIds)
        val offsets = IntArray(v.exceptionTexts.size + 1)
        val sb = StringBuilder()
        v.exceptionTexts.forEachIndexed { i, s -> sb.append(s); offsets[i + 1] = sb.length }
        o.section(T_EXC_OFFSETS, offsets)
        o.section(T_EXC_TEXT, sb.toString().toCharArray())

        o.section(T_NODE_CHAR, trie.nodeChar)
        o.section(T_NODE_END, trie.nodeEnd)
        o.section(T_WORD_LO, trie.wordLo)
        o.section(T_NODE_MAX, trie.nodeMaxProb)

        o.section(T_UNI, lm.uniCode)
        o.section(T_UNI_BOOK, lm.uniBook.values)
        o.section(T_UNI_BO, lm.uniBackoff)
        o.section(T_UNI_BO_BOOK, lm.uniBackoffBook.values)

        o.section(T_BI_START, lm.biStart)
        o.section(T_BI_WORD, lm.biWord)
        o.section(T_BI_PROB, lm.biProb)
        o.section(T_BI_BOOK, lm.biBook.values)

        o.section(T_TRI_CTX, lm.triCtx)
        o.section(T_TRI_BO, lm.triBackoff)
        o.section(T_TRI_BO_BOOK, lm.triBackoffBook.values)
        o.section(T_TRI_START, lm.triStart)
        o.section(T_TRI_WORD, lm.triWord)
        o.section(T_TRI_PROB, lm.triProb)
        o.section(T_TRI_BOOK, lm.triBook.values)
        o.finish()
    }

    fun read(input: InputStream, verifyCrc: Boolean): Dictionary {
        val r = BinaryInput(input, verifyCrc)
        if (r.int() != MAGIC) throw IOException("not a .kdict file")
        val version = r.int()
        if (version != VERSION) throw IOException("unsupported .kdict version $version (expected $VERSION)")
        val language = r.string()
        val buildTime = r.long()
        val description = r.string()
        val wordCount = r.int()
        val nodeCount = r.int()
        val bigramCount = r.int()
        val ctxCount = r.int()
        val trigramCount = r.int()
        val book = Codebook.SIZE

        val flags = r.byteSection(T_FLAGS, wordCount)
        val excIds = r.intSection(T_EXC_IDS)
        val excOffsets = r.intSection(T_EXC_OFFSETS, excIds.size + 1)
        val excChars = r.charSection(T_EXC_TEXT)
        val excTexts = Array(excIds.size) { String(excChars, excOffsets[it], excOffsets[it + 1] - excOffsets[it]) }

        val trie = CharTrie(
            nodeChar = r.charSection(T_NODE_CHAR, nodeCount),
            nodeEnd = r.intSection(T_NODE_END, nodeCount),
            wordLo = r.intSection(T_WORD_LO, nodeCount + 1),
            nodeMaxProb = r.byteSection(T_NODE_MAX, nodeCount),
        )
        val lm = NgramModel(
            wordCount = wordCount,
            uniCode = r.byteSection(T_UNI, wordCount),
            uniBook = Codebook(r.floatSection(T_UNI_BOOK, book)),
            uniBackoff = r.byteSection(T_UNI_BO, wordCount + 1),
            uniBackoffBook = Codebook(r.floatSection(T_UNI_BO_BOOK, book)),
            biStart = r.intSection(T_BI_START, wordCount + 2),
            biWord = r.intSection(T_BI_WORD, bigramCount),
            biProb = r.byteSection(T_BI_PROB, bigramCount),
            biBook = Codebook(r.floatSection(T_BI_BOOK, book)),
            triCtx = r.intSection(T_TRI_CTX, ctxCount),
            triBackoff = r.byteSection(T_TRI_BO, ctxCount),
            triBackoffBook = Codebook(r.floatSection(T_TRI_BO_BOOK, book)),
            triStart = r.intSection(T_TRI_START, ctxCount + 1),
            triWord = r.intSection(T_TRI_WORD, trigramCount),
            triProb = r.byteSection(T_TRI_PROB, trigramCount),
            triBook = Codebook(r.floatSection(T_TRI_BOOK, book)),
        )
        r.finish()
        if (trie.wordCount != wordCount) throw IOException("corrupted trie")
        val info = DictionaryInfo(language, version, buildTime, description, wordCount, bigramCount, trigramCount)
        return Dictionary(info, trie, Vocabulary(trie, flags, excIds, excTexts), lm)
    }
}
