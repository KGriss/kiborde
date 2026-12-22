package dev.kiborde.feature.translate

import dev.kiborde.feature.net.NetError
import dev.kiborde.feature.net.NetException
import dev.kiborde.feature.net.fetchRaw
import dev.kiborde.feature.net.private
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * MyMemory (https://mymemory.translated.net): free, no key, 500 characters per query and a
 * daily quota per IP. `GET /get?q=...&langpair=fr|en` (source "Autodetect" to detect).
 */
class MyMemoryTranslator(
    private val client: OkHttpClient,
    private val baseUrl: String = "https://api.mymemory.translated.net",
) : Translator {
    override val id = ID
    override val displayName = "MyMemory"
    override val maxChars = 450

    override suspend fun translate(text: String, source: String, target: String): TranslationResult {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("get")
            .addQueryParameter("q", text)
            .addQueryParameter("langpair", "${code(source)}|${code(target)}")
            .build()
        val resp = client.fetchRaw(Request.Builder().url(url).private().build())
        if (resp.code == 429) throw NetException(NetError.QUOTA, "Quota MyMemory atteint pour aujourd'hui.")
        if (resp.code >= 500) throw NetException.fromHttpStatus(resp.code)
        return parse(resp.body)
    }

    companion object {
        const val ID = "mymemory"

        internal fun code(lang: String): String = when (lang) {
            Language.AUTO -> "Autodetect"
            "zh" -> "zh-CN"
            else -> lang
        }

        private val nextAvailable = Regex(
            "NEXT AVAILABLE IN\\s+(\\d+)\\s+HOURS?\\s+(\\d+)\\s+MINUTES?",
            RegexOption.IGNORE_CASE,
        )

        /** Parses a `/get` answer; throws [NetException] (QUOTA, BAD_RESPONSE...) on failure. */
        fun parse(body: String): TranslationResult {
            val o = parseJsonObject(body)
            val details = o.str("responseDetails").orEmpty()
            val data = o.optJSONObject("responseData")
            val translated = data?.str("translatedText").orEmpty()
            val status = o.str("responseStatus")?.toIntOrNull() ?: 200

            val quota = o.optBoolean("quotaFinished", false) ||
                status == 429 ||
                details.contains("USED ALL AVAILABLE FREE TRANSLATIONS", ignoreCase = true) ||
                translated.contains("MYMEMORY WARNING", ignoreCase = true)
            if (quota) {
                val m = nextAvailable.find(details) ?: nextAvailable.find(translated)
                val msg = if (m != null) {
                    "Quota MyMemory atteint : de nouveau disponible dans ${m.groupValues[1]} h ${m.groupValues[2]} min."
                } else {
                    "Quota MyMemory atteint pour aujourd'hui."
                }
                throw NetException(NetError.QUOTA, msg)
            }
            if (status != 200) {
                val msg = when {
                    details.contains("LENGTH LIMIT", ignoreCase = true) -> "Texte trop long pour MyMemory."
                    details.contains("INVALID", ignoreCase = true) -> "Langue non prise en charge par MyMemory."
                    else -> "MyMemory a refusé la requête (code $status)."
                }
                throw NetException(NetError.BAD_RESPONSE, msg)
            }
            if (translated.isBlank()) throw NetException(NetError.BAD_RESPONSE, "MyMemory n'a pas fourni de traduction.")
            return TranslationResult(
                text = TextTools.decodeEntities(translated),
                detectedSource = data?.str("detectedLanguage")?.takeIf { it.isNotBlank() },
                provider = ID,
            )
        }
    }
}
