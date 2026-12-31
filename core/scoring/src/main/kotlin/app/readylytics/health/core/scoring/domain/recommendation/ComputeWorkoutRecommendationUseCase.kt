package app.readylytics.health.core.scoring.domain.recommendation

import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.model.domain.model.RecoveryFlag
import app.readylytics.health.core.model.domain.model.scoreStatus
import app.readylytics.health.core.model.domain.recommendation.WorkoutRecommendationDecision
import app.readylytics.health.core.model.domain.recommendation.WorkoutRecommendationReason
import app.readylytics.health.core.model.domain.recommendation.WorkoutRecommendationState
import app.readylytics.health.core.model.domain.scoring.ResidualFatigueThresholds

/**
 * Pure decision rules for the HRV-guided daily workout recommendation.
 *
 * [compute] performs no reads, clock access, Health Connect/Room lookups, or string
 * localization — every input is already resolved by the caller. The evaluation is two-phase:
 *
 * 1. **Availability.** In a fixed order (no sleep, no usable nightly HRV, still calibrating,
 *    missing circadian baseline, unusable HRV z-score/bounds), determine whether a recommendation
 *    can be formed at all. The first failing check wins; later checks are not evaluated.
 * 2. **Limiting reasons.** Once available, collect every limiting factor (illness, HRV out of range,
 *    low or missing sleep score, low or missing Readiness, high or missing fatigue) in a stable
 *    order. Illness forces [WorkoutRecommendationState.REST] but does not suppress the other reasons
 *    — all limiting reasons are preserved on the decision. Any other non-empty reason list yields
 *    [WorkoutRecommendationState.EASY].
 * 3. **Strength.** Nothing being wrong is not a reason to push. With no limiting factor, the day is
 *    [WorkoutRecommendationState.HARDER] only when Readiness and the Sleep Score both reach
 *    [HARDER_MIN_SCORE] and HRV is Optimal; otherwise it is [WorkoutRecommendationState.MODERATE],
 *    carrying each signal that fell short.
 */
class ComputeWorkoutRecommendationUseCase {
    fun compute(input: WorkoutRecommendationInput): WorkoutRecommendationDecision {
        unavailableState(input)?.let { state ->
            return WorkoutRecommendationDecision(state = state)
        }

        val limitingReasons = collectLimitingReasons(input)
        return if (limitingReasons.isNotEmpty()) {
            val isPossibleIllness = WorkoutRecommendationReason.POSSIBLE_ILLNESS in limitingReasons
            WorkoutRecommendationDecision(
                state = if (isPossibleIllness) WorkoutRecommendationState.REST else WorkoutRecommendationState.EASY,
                reasons = limitingReasons,
            )
        } else {
            decideUnlimited(input)
        }
    }

    private fun decideUnlimited(input: WorkoutRecommendationInput): WorkoutRecommendationDecision {
        val shortfalls =
            buildList {
                if (!input.readiness.isHigh()) add(WorkoutRecommendationReason.READINESS_NOT_HIGH)
                if (!input.sleepScore.isHigh()) add(WorkoutRecommendationReason.SLEEP_NOT_HIGH)
                if (input.hrvStatus != MetricStatus.OPTIMAL) add(WorkoutRecommendationReason.HRV_NOT_OPTIMAL)
            }
        return if (shortfalls.isEmpty()) {
            WorkoutRecommendationDecision(
                state = WorkoutRecommendationState.HARDER,
                reasons = listOf(WorkoutRecommendationReason.ALL_SIGNALS_STRONG),
            )
        } else {
            WorkoutRecommendationDecision(state = WorkoutRecommendationState.MODERATE, reasons = shortfalls)
        }
    }

    private fun Float?.isHigh(): Boolean = this != null && this >= HARDER_MIN_SCORE

    private fun unavailableState(input: WorkoutRecommendationInput): WorkoutRecommendationState? =
        when {
            !input.hasSleep -> WorkoutRecommendationState.NO_SLEEP
            !input.nightlyHrv.isUsableNightlyHrv() -> WorkoutRecommendationState.NO_HRV
            input.isCalibrating -> WorkoutRecommendationState.CALIBRATING
            !input.hasCircadianBaseline -> WorkoutRecommendationState.NO_CIRCADIAN_BASELINE
            !input.hasUsableHrvBaseline() -> WorkoutRecommendationState.NO_HRV_BASELINE
            else -> null
        }

    /** A nightly HRV reading is only usable when it is a positive, finite measurement. */
    private fun Float?.isUsableNightlyHrv(): Boolean = this != null && isFinite() && this > 0f

    /**
     * The HRV z-score and its bounds must all be finite, and the bounds must be strictly ordered,
     * for a low/high comparison to be meaningful. A missing z-score is never coerced to zero
     * deviation.
     */
    private fun WorkoutRecommendationInput.hasUsableHrvBaseline(): Boolean {
        val z = zLnHrv
        val low = lowHrvBound
        val high = highHrvBound
        return z != null && z.isFinite() &&
            low != null && low.isFinite() &&
            high != null && high.isFinite() &&
            low < high
    }

    private fun collectLimitingReasons(input: WorkoutRecommendationInput): List<WorkoutRecommendationReason> {
        val reasons = mutableListOf<WorkoutRecommendationReason>()

        if (RecoveryFlag.ILLNESS_ONSET in input.recoveryFlags) {
            reasons += WorkoutRecommendationReason.POSSIBLE_ILLNESS
        }

        // Availability already guaranteed these are finite and strictly ordered.
        val zLnHrv = checkNotNull(input.zLnHrv)
        val lowHrvBound = checkNotNull(input.lowHrvBound)
        val highHrvBound = checkNotNull(input.highHrvBound)
        when {
            zLnHrv < lowHrvBound -> reasons += WorkoutRecommendationReason.HRV_LOW
            zLnHrv > highHrvBound -> reasons += WorkoutRecommendationReason.HRV_HIGH
        }

        input.sleepScore
            .limitingScoreReason(
                low = WorkoutRecommendationReason.SLEEP_LOW,
                missing = WorkoutRecommendationReason.SLEEP_SCORE_MISSING,
            )?.let { reasons += it }
        input.readiness
            .limitingScoreReason(
                low = WorkoutRecommendationReason.READINESS_LOW,
                missing = WorkoutRecommendationReason.READINESS_MISSING,
            )?.let { reasons += it }

        when (ResidualFatigueThresholds.classify(input.residualFatigue, input.fatigueGain)) {
            MetricStatus.NO_DATA -> reasons += WorkoutRecommendationReason.FATIGUE_MISSING
            MetricStatus.WARNING -> reasons += WorkoutRecommendationReason.FATIGUE_HIGH
            MetricStatus.OPTIMAL, MetricStatus.NEUTRAL, MetricStatus.POOR, MetricStatus.CALIBRATING -> Unit
        }

        return reasons
    }

    /** Classifies a 0-100 score through the bands every score card uses, so guidance cannot contradict them. */
    private fun Float?.limitingScoreReason(
        low: WorkoutRecommendationReason,
        missing: WorkoutRecommendationReason,
    ): WorkoutRecommendationReason? =
        when (scoreStatus()) {
            MetricStatus.CALIBRATING -> missing
            MetricStatus.POOR, MetricStatus.WARNING -> low
            MetricStatus.NEUTRAL, MetricStatus.OPTIMAL, MetricStatus.NO_DATA -> null
        }

    private companion object {
        /** Readiness and Sleep Score a day must both reach before guidance is `HARDER`. */
        const val HARDER_MIN_SCORE = 80f
    }
}
