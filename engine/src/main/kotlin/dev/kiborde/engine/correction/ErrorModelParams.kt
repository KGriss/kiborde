package dev.kiborde.engine.correction

/**
 * Costs of the noisy-channel error model, in nats (−ln probability), relative to the literal
 * typed word (which costs 0). Defaults are tuned on the French benchmark (engine/BENCHMARK.md).
 */
data class ErrorModelParams(
    /** Touch standard deviation, as a fraction of the key width / height. */
    val sigmaX: Float = 0.40f,
    val sigmaY: Float = 0.33f,
    /** Cap of a spatial substitution cost. */
    val maxSubstitution: Float = 6.5f,
    /** Substitution when no touch position is known (long-press, resumed word): adjacent key. */
    val noTouchNeighbourSubstitution: Float = 3.5f,
    /** Substitution by a char that has no key on the layout. */
    val genericSubstitution: Float = 6.5f,
    /** Accent omitted: typed "e" for "é". */
    val accentOmitted: Float = 0.6f,
    /** Wrong accent typed: "é" for "è". */
    val accentWrong: Float = 1.2f,
    /** Accent added: typed "é" for "e". */
    val accentAdded: Float = 2.5f,
    /** Ligature typed as two letters: "oe" for "œ". */
    val digraph: Float = 0.3f,
    /** Ligature typed as its first letter only: "o" for "œ". */
    val ligatureAsOneLetter: Float = 3.0f,
    /** Apostrophe / hyphen omitted ("jai" for "j'ai", "peutetre" for "peut-être"). */
    val apostropheOmitted: Float = 0.6f,
    val hyphenOmitted: Float = 0.9f,
    /** A letter of the word was not typed. */
    val omission: Float = 4.2f,
    /** The omitted letter doubles the previous one ("apeler" for "appeler"). */
    val doubleOmission: Float = 2.4f,
    /** An extra letter was typed, on a key touching a neighbouring typed key. */
    val insertion: Float = 4.2f,
    /** An extra letter was typed, far from both neighbouring typed keys. */
    val farInsertion: Float = 6.0f,
    /** The extra letter repeats the previous typed letter ("bonjjour"). */
    val repeatInsertion: Float = 2.4f,
    /** Two adjacent letters swapped. */
    val transposition: Float = 3.8f,
)
