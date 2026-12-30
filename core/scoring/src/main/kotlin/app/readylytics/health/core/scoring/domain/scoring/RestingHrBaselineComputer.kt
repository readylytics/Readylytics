package app.readylytics.health.core.scoring.domain.scoring

import app.readylytics.health.core.model.domain.preferences.RestingHrWindow
import app.readylytics.health.core.model.domain.repository.WakeRestingHrCache
import app.readylytics.health.core.scoring.domain.scoring.sleep.WakeRestingHrCalculator
import java.time.LocalDate
import java.time.ZoneId

/**
 * Nightly populations behind the two heart-rate baselines: sleeping HR and wake-up resting HR.
 *
 * Both use the same nights ([historicalRhrWindow], valid nights only, the scored night excluded),
 * so they differ only in what was measured. Shared by the live and the backfill path, which
 * therefore can never disagree on membership.
 */
internal class RestingHrBaselineComputer(
    private val wakeRestingHrCalculator: WakeRestingHrCalculator,
) {
    fun sleepingHrHistory(
        days: List<HistoricalSleepDay>,
        scoreDay: LocalDate,
    ): List<Int> = eligibleDays(days, scoreDay).mapNotNull { it.sleepingHrBpm }

    suspend fun wakeRhrHistory(
        days: List<HistoricalSleepDay>,
        scoreDay: LocalDate,
        window: RestingHrWindow,
        zoneId: ZoneId,
        cache: WakeRestingHrCache? = null,
    ): List<Int> =
        eligibleDays(days, scoreDay).mapNotNull { day ->
            wakeRestingHrCalculator.calculate(day.coreSpan, window, zoneId, cache)
        }

    private fun eligibleDays(
        days: List<HistoricalSleepDay>,
        scoreDay: LocalDate,
    ): List<HistoricalSleepDay> = historicalRhrWindow(days, scoreDay).filter { it.canContributeToBaseline }
}

/**
 * Baseline of the wake-up resting HR over the prior nights. [bpm] is null when no prior night
 * qualifies: callers decide on a fallback, so that a population default is never mistaken for a
 * personal value.
 */
data class WakeRhrBaseline(
    val bpm: Float?,
    val sigma: Float?,
)
