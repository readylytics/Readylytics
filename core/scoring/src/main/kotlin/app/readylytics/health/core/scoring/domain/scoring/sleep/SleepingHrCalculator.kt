package app.readylytics.health.core.scoring.domain.scoring.sleep

import app.readylytics.health.core.model.domain.repository.NightCacheScope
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
        /**
         * Null when none of [sessionIds] has a heart-rate sample.
         *
         * Pass the run's [nightCache] during a walk-forward: the night is then served from it
         * instead of re-read per call.
         */
        suspend fun calculate(
            sessionIds: Set<String>,
            percentile: Int,
            nightCache: NightCacheScope? = null,
        ): Int? {
            val cached =
                nightCache
                    ?.nightValues(nightCache.sessions.filter { it.id in sessionIds })
                    ?.mapValues { it.value.orderedBpm }
                    .orEmpty()
            // A session outside the run's sessions has no cached night.
            val samples = (cached.values.flatten() + loadBpm(sessionIds - cached.keys)).sorted()
            val index = Math.round(percentile / PERCENT * (samples.size - 1)).toInt()
            return samples.getOrNull(index.coerceIn(0, samples.lastIndex.coerceAtLeast(0)))
        }

        private suspend fun loadBpm(sessionIds: Set<String>): List<Int> =
            if (sessionIds.isEmpty()) {
                emptyList()
            } else {
                scoringHistoryRepository
                    .getSleepHrProjectionForSessions(sessionIds.sorted())
                    .filter { it.sessionId in sessionIds }
                    .map { it.beatsPerMinute }
            }

        private companion object {
            const val PERCENT = 100.0
        }
    }
