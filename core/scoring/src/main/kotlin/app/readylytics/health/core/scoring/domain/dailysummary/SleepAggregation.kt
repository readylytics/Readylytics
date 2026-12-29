package app.readylytics.health.core.scoring.domain.dailysummary

import app.readylytics.health.core.model.domain.model.SleepSession
import app.readylytics.health.core.scoring.domain.scoring.LongInterval
import app.readylytics.health.core.scoring.domain.scoring.sleep.CoreRecoveryInput
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepDayAggregate
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepDayAggregator
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepDayPolicy
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepDaySegment
import app.readylytics.health.core.scoring.domain.scoring.sleep.findPreviousCoreEndZoneOffsetSeconds
import java.time.LocalDate

private const val MILLIS_PER_MINUTE = 60_000L

data class SleepAggregationContext(
    val aggregate: SleepDayAggregate,
    val scoringSession: SleepSession,
    val coreSessionIds: Set<String>,
    val allSleepIntervals: List<LongInterval>,
    val coreRecoveryInput: CoreRecoveryInput,
)

/** The scored sleep of [targetDate], or null when no session in [sessions] belongs to that day. */
internal fun aggregateSleepDay(
    sessions: List<SleepSession>,
    targetDate: LocalDate,
    policy: SleepDayPolicy,
): SleepAggregationContext? {
    // Aggregated once over the whole fetched window (not per-day via aggregateForScoreDay)
    // so the same pass also yields yesterday's/earlier days' core clusters, needed below to
    // resolve the previous-core offset independently of any baseline-window statistics.
    val aggregationResult =
        SleepDayAggregator.aggregate(
            segments = sessions.map { it.toSleepDaySegment() },
            policy = policy,
        )
    return aggregationResult.aggregates
        .firstOrNull { it.scoreDay == targetDate }
        ?.toAggregationContext(sessions, aggregationResult.aggregates)
}

private fun SleepDayAggregate.toAggregationContext(
    sessions: List<SleepSession>,
    allAggregates: List<SleepDayAggregate>,
): SleepAggregationContext? {
    val coreSessionIds = coreCluster.segments.map { it.stableId }.toSet()
    val coreSessions = sessions.filter { it.id in coreSessionIds }
    val baseSession = coreSessions.minByOrNull { it.endTime } ?: return null
    val stageTotals = architectureTotals
    val scoringSession =
        baseSession.copy(
            startTime = recoveryWindow.startTimeMs,
            endTime = recoveryWindow.endTimeMs,
            durationMinutes = totalDurationMinutes,
            efficiency = aggregateEfficiency(coreSessions),
            deepSleepMinutes = stageTotals.deepMinutes,
            remSleepMinutes = stageTotals.remMinutes,
            lightSleepMinutes = stageTotals.lightMinutes,
            awakeMinutes = stageTotals.awakeMinutes,
        )
    val allSleepIntervals =
        buildList {
            coreCluster.segments.forEach {
                add(LongInterval(it.startTimeMs, it.endTimeMs))
            }
            supplementalBlocks.forEach {
                add(LongInterval(it.segment.startTimeMs, it.segment.endTimeMs))
            }
        }
    val previousCoreEndZoneOffsetSeconds =
        findPreviousCoreEndZoneOffsetSeconds(
            allAggregates,
            scoreDay,
            coreCluster.startTimeMs,
        )
    val coreRecoveryInput = CoreRecoveryInput.from(this, previousCoreEndZoneOffsetSeconds)

    return SleepAggregationContext(
        aggregate = this,
        scoringSession = scoringSession,
        coreSessionIds = coreSessionIds,
        allSleepIntervals = allSleepIntervals,
        coreRecoveryInput = coreRecoveryInput,
    )
}

internal fun SleepSession.toSleepDaySegment(): SleepDaySegment =
    SleepDaySegment(
        stableId = id,
        startTimeMs = startTime,
        endTimeMs = endTime,
        durationMinutes =
            if (durationMinutes > 0) durationMinutes else ((endTime - startTime) / MILLIS_PER_MINUTE).toInt(),
        lightSleepMinutes = lightSleepMinutes,
        deepSleepMinutes = deepSleepMinutes,
        remSleepMinutes = remSleepMinutes,
        awakeMinutes = awakeMinutes,
        efficiency = efficiency,
        startZoneOffsetSeconds = startZoneOffsetSeconds,
        endZoneOffsetSeconds = endZoneOffsetSeconds,
        sourcePackageName = deviceName,
    )

private fun aggregateEfficiency(coreSessions: List<SleepSession>): Float {
    val weightedSessions = coreSessions.filter { it.durationMinutes > 0 }
    if (weightedSessions.isEmpty()) return 0f
    val numerator = weightedSessions.sumOf { it.efficiency.toDouble() * it.durationMinutes.toDouble() }
    val denominator = weightedSessions.sumOf { it.durationMinutes }.toDouble()
    return if (denominator > 0.0) (numerator / denominator).toFloat() else weightedSessions.first().efficiency
}
