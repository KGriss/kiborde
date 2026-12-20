package dev.kiborde.engine.correction

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals

/**
 * The grammar classifier (`fr.kgrc`) only knows the confusion sets it was trained on: the lists
 * of `tools/lm/grammar.py` must be those of [Reviser]. Parses the Python source.
 */
class ConfusionSetsSyncTest {
    private val source: String? = listOf(File("../tools/lm/grammar.py"), File("tools/lm/grammar.py"))
        .firstOrNull { it.isFile }?.readText()

    /** The string lists of the top-level Python assignment `name = [...]`. */
    private fun groups(name: String): List<List<String>> {
        val src = requireNotNull(source)
        val start = src.indexOf("\n$name = [")
        require(start >= 0) { "$name not found in grammar.py" }
        val end = src.indexOf("\n]", start)
        val body = src.substring(src.indexOf('[', start) + 1, end)
            .lines().joinToString("\n") { it.substringBefore('#') }
        return Regex("""\[([^\[\]]*)]""").findAll(body).map { g ->
            Regex(""""([^"]*)"""").findAll(g.groupValues[1]).map { it.groupValues[1] }.toList()
        }.toList()
    }

    private fun constant(name: String): Int {
        val src = requireNotNull(source)
        Regex("""(?m)^$name = (\d+)""").find(src)?.let { return it.groupValues[1].toInt() }
        // Tuple assignment: "A, B, C = 1, 2, 3".
        val line = Regex("""(?m)^([A-Z_, ]+) = ([\d, ]+)$""").findAll(src)
            .first { m -> m.groupValues[1].split(',').map { it.trim() }.contains(name) }
        val names = line.groupValues[1].split(',').map { it.trim() }
        return line.groupValues[2].split(',').map { it.trim().toInt() }[names.indexOf(name)]
    }

    @Test
    fun homophoneGroupsMatch() {
        assumeTrue(source != null)
        assertEquals(Reviser.HOMOPHONE_GROUPS, groups("HOMOPHONE_GROUPS"))
        assertEquals(Reviser.NEURAL_HOMOPHONE_GROUPS, groups("NEURAL_HOMOPHONE_GROUPS"))
    }

    @Test
    fun endingFamiliesMatch() {
        assumeTrue(source != null)
        assertEquals(Reviser.ENDING_FAMILIES, groups("ENDING_FAMILIES"))
        val exceptions = Regex("""(?m)^NO_ENDING_FORMS = \[([^\]]*)]""").find(source!!)!!.groupValues[1]
        assertEquals(Reviser.NO_ENDING_FORMS, Regex(""""([^"]*)"""").findAll(exceptions).map { it.groupValues[1] }.toList())
    }

    @Test
    fun sizesMatch() {
        assumeTrue(source != null)
        assertEquals(Reviser.MAX_CANDIDATES, constant("K"))
        assertEquals(Reviser.MIN_STEM, constant("MIN_STEM"))
        assertEquals(Reviser.MAX_VARIANTS, constant("MAX_VARIANTS"))
        assertEquals(Reviser.MAX_ACCENT_LENGTH, constant("MAX_ACCENT_LENGTH"))
        assertEquals(Reviser.AGREEMENT_FAMILY, constant("AGREEMENT_FAMILY"))
        assertEquals(Reviser.GENDER_STEM_ENDS, Regex("""(?m)^GENDER_STEM_ENDS = "([^"]*)"""").find(source!!)!!.groupValues[1])
        val accents = Regex(""""(.)": "([^"]+)"""").findAll(requireNotNull(source).substringAfter("ACCENTS = ").substringBefore("}"))
            .associate { it.groupValues[1][0] to it.groupValues[2] }
        assertEquals(Reviser.ACCENTS.mapValues { String(it.value) }, accents)
    }

    /** Same forms, in the same order, as `grammar.ending_forms` (before the vocabulary filter). */
    @Test
    fun endingFormsMatchThePythonOnes() {
        fun forms(w: String): List<String> {
            val out = ArrayList<String>()
            Reviser().endingFamily(w) { form, _ -> if (form != w && form !in out) out += form }
            return out
        }
        assertEquals(listOf("mangées", "mangés", "mangée", "manger", "mangez", "mange"), forms("mangé"))
        assertEquals(listOf("chosées", "chosés", "chosée", "choser", "chosez", "chosé", "choses", "chosent"), forms("chose"))
        assertEquals(listOf("pries", "prie", "pri", "prit"), forms("pris"))
        assertEquals(listOf("heureuxs", "heureu"), forms("heureux"))
        assertEquals(listOf("nationales", "nationals", "nationale"), forms("national"))
        assertEquals(listOf("allaies", "allaie", "allai", "allaient", "allait"), forms("allais"))
        assertEquals(listOf("saits", "sais"), forms("sait"))
        assertEquals(listOf("bureaues", "bureaus", "bureaue", "bureaux"), forms("bureau"))
        assertEquals(listOf("parties", "partis", "partie"), forms("parti"))
        assertEquals(listOf("petits", "petis"), forms("petit"))
        assertEquals(listOf("seules", "seuls", "seule"), forms("seul"))
    }
}
