package dev.kiborde.engine.benchmark

import dev.kiborde.engine.correction.CorrectionParams

/** Parses `name=value,...` overrides of [CorrectionParams] for benchmark sweeps. */
object ParamOverrides {

    fun apply(base: CorrectionParams, spec: String?): CorrectionParams {
        if (spec.isNullOrBlank()) return base
        var p = base
        for (item in spec.split(',')) {
            val (k, v) = item.split('=').let { it[0].trim() to it[1].trim() }
            val f = v.toFloatOrNull()
            val e = p.errors
            p = when (k) {
                "neuralWeight" -> p.copy(neuralWeight = f!!, predictionNeuralWeight = f)
                "predNeuralWeight" -> p.copy(predictionNeuralWeight = f!!)
                "historyWeight" -> p.copy(historyWeight = f!!, predictionHistoryWeight = f, predictionPhraseWeight = f)
                "predHistoryWeight" -> p.copy(predictionHistoryWeight = f!!, predictionPhraseWeight = f)
                "predBiHistoryWeight" -> p.copy(predictionHistoryWeight = f!!)
                "predPhraseWeight" -> p.copy(predictionPhraseWeight = f!!)
                "contextLanguage" -> p.copy(contextLanguageWeight = f!!)
                "phraseShare" -> p.copy(historyPhraseShare = f!!)
                "phraseMinCount" -> p.copy(phraseMinCount = f!!)
                "phraseMinShare" -> p.copy(phraseMinShare = f!!)
                "revMargin" -> p.copy(revision = p.revision.copy(margin = f!!))
                "revAccent" -> p.copy(revision = p.revision.copy(accentPenalty = f!!))
                "revHomophone" -> p.copy(revision = p.revision.copy(homophonePenalty = f!!))
                "revEnding" -> p.copy(revision = p.revision.copy(endingPenalty = f!!))
                "nrevMargin" -> p.copy(revision = p.revision.copy(neuralMargin = f!!))
                "nrevAccent" -> p.copy(revision = p.revision.copy(neuralAccentPenalty = f!!))
                "nrevHomophone" -> p.copy(revision = p.revision.copy(neuralHomophonePenalty = f!!))
                "nrevEnding" -> p.copy(revision = p.revision.copy(neuralEndingPenalty = f!!))
                "nrevAgreement" -> p.copy(revision = p.revision.copy(neuralAgreementPenalty = f!!))
                "nrevEndMargin" -> p.copy(revision = p.revision.copy(neuralEndMargin = f!!))
                "sigmaX" -> p.copy(errors = e.copy(sigmaX = f!!))
                "sigmaY" -> p.copy(errors = e.copy(sigmaY = f!!))
                "maxSub" -> p.copy(errors = e.copy(maxSubstitution = f!!))
                "noTouchSub" -> p.copy(errors = e.copy(noTouchNeighbourSubstitution = f!!))
                "accentOmitted" -> p.copy(errors = e.copy(accentOmitted = f!!))
                "accentWrong" -> p.copy(errors = e.copy(accentWrong = f!!))
                "accentAdded" -> p.copy(errors = e.copy(accentAdded = f!!))
                "apostrophe" -> p.copy(errors = e.copy(apostropheOmitted = f!!))
                "hyphen" -> p.copy(errors = e.copy(hyphenOmitted = f!!))
                "omission" -> p.copy(errors = e.copy(omission = f!!))
                "doubleOmission" -> p.copy(errors = e.copy(doubleOmission = f!!))
                "insertion" -> p.copy(errors = e.copy(insertion = f!!))
                "farInsertion" -> p.copy(errors = e.copy(farInsertion = f!!))
                "repeatInsertion" -> p.copy(errors = e.copy(repeatInsertion = f!!))
                "transposition" -> p.copy(errors = e.copy(transposition = f!!))
                "maxCostBase" -> p.copy(maxCostBase = f!!)
                "maxCostPerChar" -> p.copy(maxCostPerChar = f!!)
                "maxCostCap" -> p.copy(maxCostCap = f!!)
                "rootCost" -> p.copy(maxCompletionPrefixCost = f!!)
                "lmWeight" -> p.copy(lmWeight = f!!)
                "completionPenalty" -> p.copy(completionPenalty = f!!)
                "missingSpace" -> p.copy(missingSpaceCost = f!!)
                "unknownLogProb" -> p.copy(unknownWordLogProb = f!!)
                "elisionMerge" -> p.copy(elisionMergeMinLogProb = f!!)
                "langBeta" -> p.copy(languageEvidenceWeight = f!!)
                "langDecay" -> p.copy(languageEvidenceDecay = f!!)
                "unknownPerChar" -> p.copy(unknownPerChar = f!!)
                "capExtra" -> p.copy(capitalizedExtraMargin = f!!)
                "otherMargin" -> p.copy(knownOtherMargin = p.knownOtherMargin.copyOf().also { it[1] = f!! })
                "otherMaxCost" -> p.copy(knownOtherMaxCost = f!!)
                "unknownMargin" -> p.copy(unknownMargin = p.unknownMargin.copyOf().also { it[1] = f!! })
                "shortExtra" -> p.copy(shortWordExtraMargin = f!!)
                "foreignSwitch" -> p.copy(foreignSwitchPenalty = f!!)
                "foreignMin" -> p.copy(foreignMinLogProb = f!!)
                "foreignLength" -> p.copy(foreignMinLength = f!!.toInt())
                "foreignMargin" -> p.copy(foreignMargin = FloatArray(3) { f!! })
                "knownMargin" -> p.copy(knownVariantMargin = p.knownVariantMargin.copyOf().also { it[1] = f!! })
                else -> error("unknown parameter $k")
            }
        }
        return p
    }
}
