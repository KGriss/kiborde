package dev.kiborde.feature.translate

import dev.kiborde.feature.net.NetError
import dev.kiborde.feature.net.NetException
import org.json.JSONObject

/** Result of a translation. [detectedSource] is set when the provider reported the source language. */
data class TranslationResult(
    val text: String,
    val detectedSource: String? = null,
    /** Id of the provider that produced the text (see [Translator.id]). */
    val provider: String = "",
)

/**
 * A translation backend. Implementations perform network I/O (suspending, cancellable) and
 * report every failure as a [NetException] with a French message.
 *
 * Language codes passed in are ISO 639-1 codes or [Language.AUTO]; each provider maps them to
 * its own dialect.
 */
interface Translator {
    /** Matches the values of `Prefs.translatorProvider`. */
    val id: String
    val displayName: String

    /** Longest text, in characters, accepted in one call (callers chunk longer texts). */
    val maxChars: Int

    suspend fun translate(text: String, source: String, target: String): TranslationResult
}

/** JSON helpers tolerant of JSON `null` (Android's optString turns it into the string "null"). */
internal fun JSONObject.str(key: String): String? =
    if (isNull(key)) null else opt(key)?.toString()

internal fun parseJsonObject(body: String): JSONObject = try {
    JSONObject(body)
} catch (e: Exception) {
    throw NetException(NetError.BAD_RESPONSE, "Réponse inattendue du service de traduction.", e)
}
