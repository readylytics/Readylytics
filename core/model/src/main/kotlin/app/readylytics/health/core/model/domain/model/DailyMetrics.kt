package app.readylytics.health.core.model.domain.model

import java.time.LocalDate

/**
 * Canonical, rounding-safe projection of a single [DailySummary] for a date.
 *
 * Produced solely by [DailyMetricsMapper] inside the repository layer. UI, ViewModels,
 * providers, and charts read the pre-rounded/display fields here — they must never
 * re-derive baselines or re-apply rounding/formatting on metric values.
 *
 * Raw fields preserve the source values (continuous Floats) for chart axis geometry.
 * `*Rounded` fields are integer display values; `*Display` strings carry non-integer
 * formats. Null in → null out (UI renders an em dash).
 */
data class DailyMetrics(
    val date: LocalDate,
    // --- Raw passthrough (continuous values, e.g. for chart axis geometry) ---
    val nocturnalHrvRaw: Int? = null,
    val rhrBaselineRaw: Float? = null,
    val hrvBaselineMeanRaw: Float? = null,
    val hrvBaselineSdRaw: Float? = null,
    val rhrSnapshotRaw: Float? = null,
    val strainRatioRaw: Float? = null,
    // --- Rounded display integers ---
    val nocturnalHrvRounded: Int? = null,
    /** Resting HR around waking, with its own baseline. */
    val restingHeartRateRounded: Int? = null,
    val rhrBaselineRounded: Int? = null,
    /** Low percentile of the HR during sleep, with its own baseline. */
    val sleepingHeartRateRounded: Int? = null,
    val sleepingHrBaselineRounded: Int? = null,
    val hrvBaselineRounded: Int? = null,
    val sleepScoreRounded: Int? = null,
    val readinessRounded: Int? = null,
    val trainingReadinessRounded: Int? = null,
    val loadScoreRounded: Int? = null,
    val restorationRounded: Int? = null,
    val trimpRounded: Int? = null,
    val rasRounded: Int? = null,
    val rasDayScoreRounded: Int? = null,
    val spo2Rounded: Int? = null,
    // --- Baseline diffs + arrows (precomputed so tooltips need no recompute) ---
    val rhrBaselineDiff: Int? = null,
    val hrvBaselineDiff: Int? = null,
    val restingHrBaselineDiff: Int? = null,
    val rhrBaselineArrow: BaselineArrow? = null,
    val hrvBaselineArrow: BaselineArrow? = null,
    val restingHrBaselineArrow: BaselineArrow? = null,
    // --- Display strings (non-integer formats) ---
    val sleepDurationDisplay: String? = null,
    val weightKgDisplay: String? = null,
    val weightLbsDisplay: String? = null,
    val bodyFatDisplay: String? = null,
    val strainRatioDisplay: String? = null,
    val zLnHrvDisplay: String? = null,
    val hrvSigmaDisplay: String? = null,
    val bloodPressureDisplay: String? = null,
    val deepSleepPercentDisplay: String? = null,
    val remSleepPercentDisplay: String? = null,
    // --- Load source selection flags ---
    val needsRecalc: Boolean = false,
    val readinessLowConfidence: Boolean = false,
    val napDurationDisplay: String? = null,
    val napCount: Int? = null,
)

/**
 * Direction of a measured value relative to its baseline. Mapped once in
 * [DailyMetricsMapper]; UI renders the glyph via [symbol].
 */
enum class BaselineArrow(
    val symbol: String,
) {
    UP("↑"),
    DOWN("↓"),
    EQUAL("="),
    ;

    companion object {
        /** Direction of a difference to the baseline; null when there is nothing to compare. */
        fun of(delta: Int?): BaselineArrow? =
            when {
                delta == null -> null
                delta > 0 -> UP
                delta < 0 -> DOWN
                else -> EQUAL
            }
    }
}
