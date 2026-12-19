package dev.kiborde.feature.translate

import dev.kiborde.feature.net.NetError
import dev.kiborde.feature.net.NetException
import dev.kiborde.feature.net.fetchRaw
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.FormBody
import org.json.JSONArray

/**
 * LibreTranslate (self-hosted or hosted instance). `POST {url}/translate` with `q`, `source`,
 * `target`, `format=text` and an optional `api_key`. The official libretranslate.com instance
 * requires a paid key; any self-hosted server works without one.
 */
class LibreTranslator(
    private val client: OkHttpClient,
    private val baseUrl: String,
    private val apiKey: String,
) : Translator {
    override val id = ID
    override val displayName = "LibreTranslate"
    override val maxChars = 1500

    /** False when the instance is the official one and no key is configured: it would always refuse. */
    val isUsable: Boolean
        get() = baseUrl.toHttpUrlOrNull() != null &&
            !(baseUrl.contains("libretranslate.com") && apiKey.isBlank())

    override suspend fun translate(text: String, source: String, target: String): TranslationResult {
        val root = baseUrl.trim().trimEnd('/').toHttpUrlOrNull()
            ?: throw NetException(NetError.BAD_RESPONSE, "Adresse LibreTranslate invalide (voir les réglages).")
        val url = root.newBuilder().addPathSegment("translate").build()
        val form = FormBody.Builder()
            .add("q", text)
            .add("source", source)
            .add("target", target)
            .add("format", "text")
            .apply { if (apiKey.isNotBlank()) add("api_key", apiKey) }
            .build()
        val resp = client.fetchRaw(Request.Builder().url(url).post(form).build())
        return parse(resp.code, resp.body)
    }

    companion object {
        const val ID = "libretranslate"

        fun parse(httpCode: Int, body: String): TranslationResult {
            if (httpCode == 429) throw NetException(NetError.QUOTA, "Quota LibreTranslate atteint.")
            val o = parseJsonObject(body)
            val err = o.str("error")
            if (err != null || httpCode !in 200..299) {
                val msg = err.orEmpty()
                throw when {
                    httpCode == 401 || httpCode == 403 || msg.contains("API key", true) ->
                        NetException(NetError.BLOCKED, "LibreTranslate : clé API requise ou invalide (voir les réglages).")
                    msg.contains("limit", true) || msg.contains("too many", true) ->
                        NetException(NetError.QUOTA, "Quota LibreTranslate atteint.")
                    httpCode >= 500 -> NetException.fromHttpStatus(httpCode)
                    else -> NetException(NetError.BAD_RESPONSE, "LibreTranslate : ${msg.ifBlank { "erreur $httpCode" }}")
                }
            }
            val t = o.str("translatedText")
            if (t.isNullOrBlank()) throw NetException(NetError.BAD_RESPONSE, "LibreTranslate n'a pas fourni de traduction.")
            val detected = when (val d = o.opt("detectedLanguage")) {
                is org.json.JSONObject -> d.str("language")
                is JSONArray -> d.optJSONObject(0)?.str("language")
                else -> null
            }
            return TranslationResult(TextTools.decodeEntities(t), detected?.takeIf { it.isNotBlank() }, ID)
        }
    }
}
