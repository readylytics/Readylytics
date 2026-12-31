package app.readylytics.health.feature.sleep.usecase

import app.readylytics.health.core.model.data.preferences.SettingsDefaults
import app.readylytics.health.core.model.di.IoDispatcher
import app.readylytics.health.core.model.domain.model.DailyMetrics
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.scoringZone
import app.readylytics.health.core.model.domain.repository.DailyMetricsRepository
import app.readylytics.health.core.model.domain.repository.DailySummaryRepository
import app.readylytics.health.core.model.domain.repository.HeartRateRepository
import app.readylytics.health.core.model.domain.repository.HeartRateResolution
import app.readylytics.health.core.model.domain.repository.HeartRateSeries
import app.readylytics.health.core.model.domain.repository.HrvRecordData
import app.readylytics.health.core.model.domain.repository.SleepSessionData
import app.readylytics.health.core.model.domain.repository.SleepSessionRepository
import app.readylytics.health.core.model.domain.repository.SleepStageData
import app.readylytics.health.core.scoring.domain.dashboard.METRIC_HISTORY_DAYS
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepDayPolicy
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepDaySegment
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepTrendDay
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepTrendDayAssembler
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** The preferences that decide how sleep sessions are grouped into days and rated. */
data class SleepScoringPrefs(
    val scoringZoneId: ZoneId,
    val coreMergeGapMinutes: Int,
    val supplementalCutoffMinutesOfDay: Int,
    val minimumCountedSleepSegmentMinutes: Int,
    val supplementalArchitectureCoveragePercent: Int,
    val goalSleepHours: Float,
    val rhrOptimalThreshold: Float = SettingsDefaults.RHR_OPTIMAL_THRESHOLD,
    val rhrWarningThreshold: Float = SettingsDefaults.RHR_WARNING_THRESHOLD,
)

internal fun UserPreferences.toSleepScoringPrefs() =
    SleepScoringPrefs(
        scoringZoneId = scoringZone(),
        coreMergeGapMinutes = coreMergeGapMinutes,
        supplementalCutoffMinutesOfDay = supplementalCutoffMinutesOfDay,
        minimumCountedSleepSegmentMinutes = minimumCountedSleepSegmentMinutes,
        supplementalArchitectureCoveragePercent = supplementalArchitectureCoveragePercent,
        goalSleepHours = goalSleepHours,
        rhrOptimalThreshold = rhrOptimalThreshold,
        rhrWarningThreshold = rhrWarningThreshold,
    )

/** One selected day, plus a trend of [trendDayCount] days that ends on it. */
data class SleepDayRequest(
    val date: LocalDate,
    val trendDayCount: Int,
    val prefs: SleepScoringPrefs,
) {
    val trendStart: LocalDate = date.minusDays((trendDayCount - 1).toLong())

    fun startOfDayMs(day: LocalDate): Long =
        day
            .atStartOfDay(prefs.scoringZoneId)
            .toInstant()
            .toEpochMilli()
}

/** Everything stored about the night that ended on the selected day. */
data class SleepNight(
    val session: SleepSessionData?,
    val stages: List<SleepStageData>,
    val heartRate: HeartRateSeries,
    val hrvSamples: List<HrvRecordData>,
)

data class SleepDay(
    val summary: DailySummary?,
    /** The stored summaries the card charts and the previous day's comparison are read from. */
    val recentSummaries: List<DailySummary>,
    val metrics: DailyMetrics?,
    val night: SleepNight,
    val trendDays: List<SleepTrendDay>,
)

/** Observes all stored data the Sleep tab shows for one day. */
class ObserveSleepDayUseCase
    @Inject
    constructor(
        private val dailySummaryRepository: DailySummaryRepository,
        private val dailyMetricsRepository: DailyMetricsRepository,
        private val sleepSessionRepository: SleepSessionRepository,
        private val heartRateRepository: HeartRateRepository,
        private val clock: Clock,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) {
        operator fun invoke(request: SleepDayRequest): Flow<SleepDay> =
            combine(
                observeSummary(request),
                dailySummaryRepository
                    .observeSince(request.startOfDayMs(request.date.minusDays(METRIC_HISTORY_DAYS - 1L)))
                    .flowOn(ioDispatcher),
                dailyMetricsRepository.observeByDate(request.date),
                observeNight(request),
                observeTrendDays(request),
                ::SleepDay,
            )

        /** Today's summary can still change; the summary of a past day is read once. */
        private fun observeSummary(request: SleepDayRequest): Flow<DailySummary?> {
            val dayStartMs = request.startOfDayMs(request.date)
            val today = LocalDate.now(clock.withZone(request.prefs.scoringZoneId))
            return if (request.date == today) {
                dailySummaryRepository.observeSince(dayStartMs).map { it.firstOrNull() }
            } else {
                flow { emit(dailySummaryRepository.getByDate(dayStartMs)) }
            }
        }

        @OptIn(ExperimentalCoroutinesApi::class)
        private fun observeNight(request: SleepDayRequest): Flow<SleepNight> {
            val sessionFlow =
                sleepSessionRepository.observeFirstSessionEndingInRange(
                    request.startOfDayMs(request.date),
                    request.startOfDayMs(request.date.plusDays(1)),
                )
            return combine(
                sessionFlow,
                sessionFlow.flatMapLatest { session ->
                    if (session == null) {
                        flowOf(emptyList())
                    } else {
                        sleepSessionRepository.observeSessionStages(session.id)
                    }
                },
                sessionFlow.flatMapLatest { session ->
                    if (session == null) {
                        flowOf(HeartRateSeries(emptyList(), HeartRateResolution.RAW))
                    } else {
                        heartRateRepository.observeSleepHrTimelineForSession(session.id)
                    }
                },
                sessionFlow.flatMapLatest { session ->
                    if (session == null) {
                        flowOf(emptyList())
                    } else {
                        heartRateRepository.observeSleepHrvTimelineForSession(session.id)
                    }
                },
                ::SleepNight,
            )
        }

        private fun observeTrendDays(request: SleepDayRequest): Flow<List<SleepTrendDay>> =
            sleepSessionRepository
                // Sessions that began before the first trend day can still belong to it.
                .observeSince(request.startOfDayMs(request.trendStart.minusDays(2)))
                .map { sessions ->
                    SleepTrendDayAssembler.assemble(
                        segments = sessions.map(SleepSessionData::toSleepDaySegment),
                        rangeStart = request.trendStart,
                        rangeDays = request.trendDayCount,
                        policy = request.prefs.toSleepDayPolicy(),
                    )
                }
    }

private fun SleepScoringPrefs.toSleepDayPolicy() =
    SleepDayPolicy(
        coreMergeGapMinutes = coreMergeGapMinutes,
        supplementalCutoffMinutesOfDay = supplementalCutoffMinutesOfDay,
        minimumCountedSleepSegmentMinutes = minimumCountedSleepSegmentMinutes,
        supplementalArchitectureCoveragePercent = supplementalArchitectureCoveragePercent,
        scoringZoneId = scoringZoneId,
    )

private fun SleepSessionData.toSleepDaySegment(): SleepDaySegment {
    val normalizedDurationMinutes =
        if (durationMinutes > 0) {
            durationMinutes
        } else {
            ((endTime - startTime) / 60_000L).toInt()
        }
    return SleepDaySegment(
        stableId = id,
        startTimeMs = startTime,
        endTimeMs = endTime,
        durationMinutes = normalizedDurationMinutes,
        lightSleepMinutes = lightSleepMinutes,
        deepSleepMinutes = deepSleepMinutes,
        remSleepMinutes = remSleepMinutes,
        awakeMinutes = awakeMinutes,
        efficiency = efficiency,
        startZoneOffsetSeconds = startZoneOffsetSeconds,
        endZoneOffsetSeconds = endZoneOffsetSeconds,
        sourcePackageName = deviceName,
    )
}
