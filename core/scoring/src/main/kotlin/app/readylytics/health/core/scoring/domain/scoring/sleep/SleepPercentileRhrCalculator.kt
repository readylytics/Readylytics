package app.readylytics.health.core.scoring.domain.scoring.sleep

import app.readylytics.health.core.model.domain.model.SleepSession
import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
import app.readylytics.health.core.model.domain.repository.WalkForwardBaselineContext
import app.readylytics.health.core.model.domain.scoring.ScoringConstants
import app.readylytics.health.core.scoring.domain.util.median
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

@Singleton
class SleepPercentileRhrCalculator
    @Inject
    constructor(
        private val scoringHistoryRepository: ScoringHistoryRepository,
    ) {
        data class SleepPercentileRhrResult(
            val currentRestingHr: Int?,
            val restingHrBaseline: Int?,
            val restingHrRatio: Float?,
        )

        /**
         * Pass [baselineContext] with the run's [sourceGen] and [snapshotId] during a walk-forward:
         * the 30-night window is then served from the run's night cache instead of re-read per call.
         */
        suspend fun collect(
            session: SleepSession,
            dayMidnight: Instant,
            percentile: Int = 5,
            currentSessionIds: Set<String> = setOf(session.id),
            baselineContext: WalkForwardBaselineContext? = null,
            sourceGen: Long = 0L,
            snapshotId: String = "",
        ): SleepPercentileRhrResult {
            val baselineFrom = dayMidnight.minus(ScoringConstants.BASELINE_DAYS, ChronoUnit.DAYS).toEpochMilli()
            val sessions =
                scoringHistoryRepository.getSleepSessionsBetween(
                    baselineFrom,
                    dayMidnight.plus(1, ChronoUnit.DAYS).toEpochMilli() - 1,
                )
            val effectiveCurrentSessionIds =
                currentSessionIds
                    .ifEmpty { setOf(session.id) }
            val bpmBySession =
                if (baselineContext != null) {
                    val cached =
                        baselineContext
                            .nightValuesForSessions(sessions, sourceGen, snapshotId)
                            .mapValues { it.value.orderedBpm }
                    // A current session outside the window has no cached night.
                    cached + loadOrderedBpm(effectiveCurrentSessionIds - cached.keys)
                } else {
                    loadOrderedBpm(sessions.map { it.id }.toSet() + effectiveCurrentSessionIds)
                }

            // Expects ascending values: see loadOrderedBpm and NightValues.orderedBpm.
            fun List<Int>?.getPercentileValue(percentile: Int): Int? =
                this?.takeIf { it.isNotEmpty() }?.let { bpm ->
                    bpm[Math.round((percentile / 100.0) * (bpm.size - 1)).toInt().coerceIn(0, bpm.size - 1)]
                }

            val currentRestingHr =
                effectiveCurrentSessionIds
                    .sorted()
                    .flatMap { sessionId -> bpmBySession[sessionId].orEmpty() }
                    .sorted()
                    .getPercentileValue(percentile)

            val historicSessions = sessions.filterNot { it.id in effectiveCurrentSessionIds }
            val historicRestingHrs =
                historicSessions.mapNotNull { s ->
                    bpmBySession[s.id].getPercentileValue(percentile)
                }

            val restingHrBaseline =
                if (historicRestingHrs.isNotEmpty()) {
                    historicRestingHrs.median().roundToInt()
                } else {
                    null
                }

            val restingHrRatio =
                if (currentRestingHr != null && restingHrBaseline != null && restingHrBaseline > 0) {
                    currentRestingHr.toFloat() / restingHrBaseline.toFloat()
                } else {
                    null
                }

            return SleepPercentileRhrResult(currentRestingHr, restingHrBaseline, restingHrRatio)
        }

        /** Each session's sleep heart rate, ascending, as the projection query orders it. */
        private suspend fun loadOrderedBpm(sessionIds: Set<String>): Map<String, List<Int>> =
            if (sessionIds.isEmpty()) {
                emptyMap()
            } else {
                scoringHistoryRepository
                    .getSleepHrProjectionForSessions(sessionIds.toList())
                    .groupBy({ it.sessionId }, { it.beatsPerMinute })
            }
    }
