package app.readylytics.health.core.scoring.domain.scoring

import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
import app.readylytics.health.core.model.domain.repository.WalkForwardBaselineContext
import java.time.LocalDate
import java.time.ZoneId

/**
 * The maturity count through [endDay], from the run's cache when there is one. Every scoring caller
 * goes through here: the uncached query reads all retained nights each time.
 */
internal suspend fun ScoringHistoryRepository.countEligibleSleepDaysThrough(
    endDay: LocalDate,
    zoneId: ZoneId,
    baselineContext: WalkForwardBaselineContext?,
): Int? =
    if (baselineContext != null) {
        baselineContext.eligibleSleepDaysThrough(this, endDay, zoneId)
    } else {
        countEligibleSleepDaysThrough(endDay, zoneId)
    }
