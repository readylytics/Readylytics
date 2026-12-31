package app.readylytics.health.core.model.domain.recommendation

import kotlinx.serialization.Serializable

/**
 * Terminal states an HRV-guided workout recommendation can resolve to.
 *
 * [REST], [EASY], [MODERATE], and [HARDER] are the four available guidance outcomes. The remaining
 * values are "unavailable" states: the evaluator could not form a guidance opinion because a
 * required input was missing, still calibrating, or otherwise unusable. Callers should treat every
 * unavailable value as "no recommendation today" rather than attempt to infer a training intensity
 * from it.
 */
@Serializable
enum class WorkoutRecommendationState {
    REST,
    EASY,
    MODERATE,
    HARDER,
    NO_SLEEP,
    NO_HRV,
    CALIBRATING,
    NO_CIRCADIAN_BASELINE,
    NO_HRV_BASELINE,
}

/**
 * Individual factors that explain today's recommended training intensity.
 *
 * [POSSIBLE_ILLNESS] through [FATIGUE_MISSING] are limiting: any of them holds guidance at `EASY` or
 * below. [READINESS_NOT_HIGH], [SLEEP_NOT_HIGH], and [HRV_NOT_OPTIMAL] limit nothing; they explain
 * why an otherwise unremarkable day is `MODERATE` rather than `HARDER`. [ALL_SIGNALS_STRONG] is the
 * sole reason attached to a `HARDER` decision.
 */
@Serializable
enum class WorkoutRecommendationReason {
    POSSIBLE_ILLNESS,
    HRV_LOW,
    HRV_HIGH,
    SLEEP_LOW,
    READINESS_LOW,
    FATIGUE_HIGH,
    SLEEP_SCORE_MISSING,
    READINESS_MISSING,
    FATIGUE_MISSING,
    READINESS_NOT_HIGH,
    SLEEP_NOT_HIGH,
    HRV_NOT_OPTIMAL,
    ALL_SIGNALS_STRONG,
}

/**
 * Output of [app.readylytics.health.core.scoring.domain.recommendation.ComputeWorkoutRecommendationUseCase].
 *
 * [reasons] is empty only for the unavailable [WorkoutRecommendationState] values; every REST,
 * EASY, MODERATE, or HARDER decision carries at least one reason.
 */
@Serializable
data class WorkoutRecommendationDecision(
    val state: WorkoutRecommendationState,
    val reasons: List<WorkoutRecommendationReason> = emptyList(),
)
