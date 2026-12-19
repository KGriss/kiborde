package dev.kiborde.feature.translate

/** Pure text helpers used by the translation providers (unit tested). */
object TextTools {

    /** One piece of the input with the whitespace that surrounded it, so it can be restored. */
    data class Chunk(val leading: String, val body: String, val trailing: String)

    /**
     * Splits [text] into chunks of at most [maxLen] characters, cutting at sentence ends, then at
     * line breaks, then at spaces, and as a last resort anywhere. Leading and trailing whitespace
     * of each chunk is kept aside (providers trim their input) so the original layout survives
     * a round trip: `chunks.joinToString("") { it.leading + it.body + it.trailing } == text`.
     */
    fun chunk(text: String, maxLen: Int): List<Chunk> {
        require(maxLen > 0)
        if (text.isEmpty()) return emptyList()
        val pieces = ArrayList<String>()
        // Sentence-ish pieces: keep the terminator and following whitespace with the piece.
        val sentence = Regex("[^.!?…\\n]*(?:[.!?…]+|\\n)+\\s*|[^.!?…\\n]+$")
        for (m in sentence.findAll(text)) if (m.value.isNotEmpty()) pieces += m.value
        if (pieces.isEmpty()) pieces += text
        val out = ArrayList<String>()
        val cur = StringBuilder()
        for (p in pieces) {
            val parts = if (p.length > maxLen) hardSplit(p, maxLen) else listOf(p)
            for (part in parts) {
                if (cur.isNotEmpty() && cur.length + part.length > maxLen) {
                    out += cur.toString()
                    cur.clear()
                }
                cur.append(part)
            }
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out.map { raw ->
            val body = raw.trim()
            val start = raw.indexOf(body)
            Chunk(raw.substring(0, start), body, raw.substring(start + body.length))
        }
    }

    private fun hardSplit(s: String, maxLen: Int): List<String> {
        val res = ArrayList<String>()
        var rest = s
        while (rest.length > maxLen) {
            var cut = rest.lastIndexOf(' ', maxLen)
            if (cut <= 0) cut = maxLen else cut += 1
            // never split a surrogate pair
            if (cut < rest.length && Character.isLowSurrogate(rest[cut])) cut -= 1
            res += rest.substring(0, cut)
            rest = rest.substring(cut)
        }
        if (rest.isNotEmpty()) res += rest
        return res
    }

    private val entity = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos|nbsp);")

    /** Decodes the handful of HTML entities some translation engines leave in their answers. */
    fun decodeEntities(s: String): String {
        if (s.indexOf('&') < 0) return s
        return entity.replace(s) { m ->
            when (val e = m.groupValues[1]) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                "nbsp" -> " "
                else -> {
                    val cp = if (e.startsWith("#x")) e.substring(2).toIntOrNull(16) else e.substring(1).toIntOrNull()
                    if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
                }
            }
        }
    }
}
