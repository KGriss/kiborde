package dev.kiborde.engine.gesture

/**
 * Tunable parameters of the gesture decoder. Distances are in normalised units (1 = the most
 * common key width). Defaults are the best values found with the gesture benchmark
 * (`./gradlew :engine:gestureBenchmark`, see engine/GESTURE.md).
 */
data class GestureParams(
    /** Points of the resampled trace and of each ideal path. */
    val samplePoints: Int = 40,
    /** Vertical scale applied to y before measuring distances (keys are taller than wide). */
    val yScale: Float = 1.0f,

    // ---- Candidate pruning ----
    /** Words of each dictionary that can be swiped (most frequent first), elisions excluded. */
    val dictionaryWords: Int = 60_000,
    /** Elided combinations ("l'homme") per elision: its most probable stored successors. */
    val successorsPerElision: Int = 3_000,
    /** Max distance between the trace's first point and the first key of a candidate. */
    val startRadius: Float = 1.05f,
    /** Max distance between the trace's last point and the last key of a candidate. */
    val endRadius: Float = 1.35f,
    /** Every inner key of a candidate must be within this distance of the trace, in order. */
    val passRadius: Float = 1.2f,
    /** Trace length L vs ideal length I: minRatio·I − slack <= L <= maxRatio·I + slack. */
    val minLengthRatio: Float = 0.5f,
    val maxLengthRatio: Float = 1.8f,
    val lengthSlack: Float = 1.0f,

    // ---- Gesture likelihood (nats): −(location·DTW + letters·Σd² + shape·shapeDistance) ----
    /** Sakoe-Chiba band of the DTW, as a fraction of [samplePoints]. */
    val dtwBand: Float = 0.25f,
    val locationWeight: Float = 12f,
    val letterWeight: Float = 1.5f,
    val shapeWeight: Float = 6f,
    /** Candidates whose gesture score is this far below the best one are dropped before the LM. */
    val gestureMargin: Float = 16f,

    // ---- Language model ----
    /** Weight of ln P(word | context) against the gesture likelihood. */
    val lmWeight: Float = 1.0f,
    /** History interpolation weight (same meaning as `CorrectionParams.historyWeight`). */
    val historyWeight: Float = 0.15f,
    /** Score penalty of vulgar words. */
    val vulgarPenalty: Float = 3.0f,
)
