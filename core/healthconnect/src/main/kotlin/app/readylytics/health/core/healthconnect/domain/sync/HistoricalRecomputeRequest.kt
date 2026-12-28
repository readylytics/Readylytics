package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.scoring.TrainingReadinessConfig
import app.readylytics.health.core.model.domain.sync.RecalcTrigger
import app.readylytics.health.core.model.domain.sync.ScoreInvalidation

/** What a background run of [HistoricalRecomputeOrchestrator] should do. */
sealed interface HistoricalRecomputeRequest {
    /** Re-derives Training Readiness from stored summaries with [config], then records it as applied. */
    data class TrainingReadinessProjection(
        val config: TrainingReadinessConfig,
    ) : HistoricalRecomputeRequest

    /** One-time removal of workouts left behind by a deselected device. */
    data object SelectedWorkoutRepair : HistoricalRecomputeRequest

    /**
     * A full resync, or with [recomputeOnly] a re-score without reading Health Connect. A
     * recompute-only run without an [explicitRange] drains the pending dirty tickets.
     */
    data class Recompute(
        val recomputeOnly: Boolean = false,
        val explicitRange: ScoreInvalidation.AffectedRange? = null,
        val runId: String? = null,
        val trigger: RecalcTrigger = RecalcTrigger.SETTINGS_CHANGE,
        val triggerDetail: String? = null,
    ) : HistoricalRecomputeRequest
}
