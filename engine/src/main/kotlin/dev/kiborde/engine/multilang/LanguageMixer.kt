package dev.kiborde.engine.multilang

import kotlin.math.ln

/**
 * Adaptive language priors for multilingual typing. Each language starts from its configured
 * weight; after each committed word the priors move towards the languages that explain the
 * recent words best (exponentially decaying evidence), so a user switching to English gets
 * English corrections within a word or two, and back.
 */
internal class LanguageMixer(
    /** Weight of the accumulated evidence in the priors. */
    private var beta: Float = 0.35f,
    /** Per-word decay of the evidence (memory of about 1 / (1 - decay) words). */
    private var decay: Float = 0.6f,
) {
    private var baseLog = FloatArray(0)
    private var evidence = FloatArray(0)
    private val priors = FloatArray(MAX_LANGUAGES)

    val size: Int get() = baseLog.size

    fun setRates(beta: Float, decay: Float) {
        this.beta = beta
        this.decay = decay
        recompute()
    }

    /** Resets with the configured [weights] (any positive scale). */
    fun configure(weights: FloatArray) {
        val sum = weights.sum().takeIf { it > 0f } ?: 1f
        baseLog = FloatArray(weights.size) { ln((weights[it] / sum).coerceAtLeast(1e-4f)) }
        evidence = FloatArray(weights.size)
        recompute()
    }

    /**
     * Adds the evidence of one committed word: [logLikelihoods] are ln P(word | context) in each
     * language (use a floor such as the unknown-word log-probability when unknown).
     */
    fun observe(logLikelihoods: FloatArray) {
        if (size < 2) return
        val max = logLikelihoods.max()
        for (k in evidence.indices) {
            val delta = (logLikelihoods[k] - max).coerceAtLeast(-MAX_WORD_EVIDENCE)
            evidence[k] = decay * evidence[k] + delta
        }
        recompute()
    }

    /** ln prior of language [k] (0 when only one language is enabled). */
    fun logPrior(k: Int): Float = if (size < 2) 0f else priors[k]

    private fun recompute() {
        if (size < 2) return
        var norm = 0.0
        val raw = FloatArray(size) { baseLog[it] + beta * evidence[it] }
        val max = raw.max()
        for (k in 0 until size) norm += kotlin.math.exp((raw[k] - max).toDouble())
        val logNorm = max + ln(norm).toFloat()
        for (k in 0 until size) priors[k] = raw[k] - logNorm
    }

    private companion object {
        const val MAX_LANGUAGES = 8
        const val MAX_WORD_EVIDENCE = 8f
    }
}
