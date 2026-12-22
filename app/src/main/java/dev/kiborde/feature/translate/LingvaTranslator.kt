package dev.kiborde.feature.translate

import dev.kiborde.feature.net.NetError
import dev.kiborde.feature.net.NetException
import dev.kiborde.feature.net.fetchRaw
import dev.kiborde.feature.net.private
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Lingva Translate, an open-source front-end for Google Translate (`GET /api/v1/{src}/{tgt}/{text}`).
 * Public instances come and go and several sit behind anti-bot pages, so [instances] are tried
 * in order and the first one that answers wins. Verified 2026-12: lingva.ml and
 * lingva.garudalinux.org answer with a Cloudflare challenge, lingva.vercel.app returns
 * HTTP 500, lingva.lunar.icu does not resolve — the default list is kept so the provider
 * recovers when an instance comes back, and Kiborde falls back to MyMemory meanwhile.
 */
class LingvaTranslator(
    private val client: OkHttpClient,
    private val instances: List<String> = DEFAULT_INSTANCES,
) : Translator {
    override val id = ID
    override val displayName = "Lingva"
    override val maxChars = 1000

    override suspend fun translate(text: String, source: String, target: String): TranslationResult {
        var firstError: NetException? = null
        for (base in instances) {
            try {
                val url = base.toHttpUrl().newBuilder()
                    .addPathSegments("api/v1")
                    .addPathSegment(code(source))
                    .addPathSegment(code(target))
                    .addPathSegment(text)
                    .build()
                val resp = client.fetchRaw(Request.Builder().url(url).private().build())
                if (!resp.isSuccessful) throw NetException.fromHttpStatus(resp.code)
                return parse(resp.body)
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetException) {
                if (firstError == null) firstError = e
                // No connectivity at all: the other instances will not do better.
                if (e.kind == NetError.OFFLINE) throw e
            }
        }
        throw firstError ?: NetException(NetError.UNKNOWN, "Aucune instance Lingva disponible.")
    }

    companion object {
        const val ID = "lingva"
        val DEFAULT_INSTANCES = listOf(
            "https://lingva.ml",
            "https://lingva.lunar.icu",
            "https://lingva.garudalinux.org",
            "https://lingva.thedaviddelta.com",
        )

        internal fun code(lang: String): String = lang // "auto" and ISO codes ("zh" = simplified)

        fun parse(body: String): TranslationResult {
            val o = parseJsonObject(body)
            val err = o.str("error")
            if (err != null) throw NetException(NetError.SERVER, "Lingva : $err")
            val t = o.str("translation")
            if (t.isNullOrBlank()) throw NetException(NetError.BAD_RESPONSE, "Lingva n'a pas fourni de traduction.")
            return TranslationResult(
                text = TextTools.decodeEntities(t),
                detectedSource = o.optJSONObject("info")?.str("detectedSource")?.takeIf { it.isNotBlank() },
                provider = ID,
            )
        }
    }
}
