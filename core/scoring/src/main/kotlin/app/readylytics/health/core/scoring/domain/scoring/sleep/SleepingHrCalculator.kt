package app.readylytics.health.core.scoring.domain.scoring.sleep

import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sleeping HR: a low percentile of all heart-rate samples recorded during the core sleep.
 *
 * This is a sleeping floor, not a resting HR. It drives restoration, z-scores and recovery flags;
 * the resting HR shown to the user and used by the load formulas is [WakeRestingHrCalculator]'s.
 */
@Singleton
class SleepingHrCalculator
    @Inject
    constructor(
        private val scoringHistoryRepository: ScoringHistoryRepository,
    ) {
        /** Null when none of [sessionIds] has a heart-rate sample. */
        suspend fun calculate(
            sessionIds: Set<String>,
            percentile: Int,
        ): Int? {
            val samples =
                scoringHistoryRepository
                    .getSleepHrProjectionForSessions(sessionIds.sorted())
                    .filter { it.sessionId in sessionIds }
                    .map { it.beatsPerMinute }
                    .sorted()
            val index = Math.round(percentile / PERCENT * (samples.size - 1)).toInt()
            return samples.getOrNull(index.coerceIn(0, samples.lastIndex.coerceAtLeast(0)))
        }

        private companion object {
            const val PERCENT = 100.0
        }
    }
