package app.readylytics.health.core.scoring.domain.cardio

import app.readylytics.health.core.model.domain.model.HealthZone
import app.readylytics.health.core.model.domain.model.ZoneBand
import app.readylytics.health.core.scoring.domain.cardio.TrainingStressBalanceCalculator.Companion.FATIGUED_THRESHOLD
import app.readylytics.health.core.scoring.domain.cardio.TrainingStressBalanceCalculator.Companion.FRESH_THRESHOLD
import app.readylytics.health.core.scoring.domain.cardio.TrainingStressBalanceCalculator.Companion.HIGH_RISK_THRESHOLD

/**
 * How good each level of the training stress balance is. Only the productive range counts as optimal: being
 * fresher is fine before a race, but builds no fitness.
 */
val TsbZoneBands: List<ZoneBand> =
    listOf(
        ZoneBand(Double.NEGATIVE_INFINITY, HIGH_RISK_THRESHOLD.toDouble(), HealthZone.CRITICAL),
        ZoneBand(HIGH_RISK_THRESHOLD.toDouble(), FATIGUED_THRESHOLD.toDouble(), HealthZone.WARNING),
        ZoneBand(FATIGUED_THRESHOLD.toDouble(), FRESH_THRESHOLD.toDouble(), HealthZone.OPTIMAL),
        ZoneBand(FRESH_THRESHOLD.toDouble(), Double.POSITIVE_INFINITY, HealthZone.NEUTRAL),
    )
