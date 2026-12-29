package app.readylytics.health.feature.vitals.usecase

import app.readylytics.health.core.model.di.IoDispatcher
import app.readylytics.health.core.model.domain.model.DailyMetrics
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.preferences.UnitSystem
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.preferences.scoringZone
import app.readylytics.health.core.model.domain.repository.DailyMetricsRepository
import app.readylytics.health.core.model.domain.repository.DailySummaryRepository
import app.readylytics.health.core.model.domain.service.BodyTemperatureBaselineProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** The preferences that change the trend charts. Any other preference must not rebuild them. */
data class VitalsChartPreferences(
    val scoringZone: ZoneId,
    val unitSystem: UnitSystem,
    val rhrBaselineOverride: Float?,
    val hrvBaselineOverride: Float?,
    val rhrOptimalThreshold: Float,
    val rhrWarningThreshold: Float,
    val hrvOptimalThreshold: Float,
    val hrvWarningThreshold: Float,
)

data class VitalsRangeWindow(
    val fromMs: Long,
    val startDate: LocalDate,
    val selectedMidnightMs: Long,
    val isToday: Boolean,
)

data class VitalsHistory(
    val window: VitalsRangeWindow,
    val latestSummary: DailySummary?,
    val summaries: List<DailySummary>,
)

/** A value together with the day it belongs to, so a late value can't be shown for another day. */
data class Dated<T>(
    val date: LocalDate,
    val value: T?,
) {
    fun valueFor(day: LocalDate): T? = value.takeIf { date == day }
}

data class VitalsDayInputs(
    val preferences: UserPreferences,
    val metrics: Dated<DailyMetrics>,
    val bodyTemperatureBaseline: Dated<Float>,
)

/**
 * Observes what the Vitals tab shows. History and the selected day's inputs are separate streams, because
 * only the first one requires the trend charts to be rebuilt.
 */
class ObserveVitalsOverviewUseCase
    @Inject
    constructor(
        private val dailySummaryRepository: DailySummaryRepository,
        private val dailyMetricsRepository: DailyMetricsRepository,
        private val bodyTemperatureBaselineProvider: BodyTemperatureBaselineProvider,
        private val settingsRepo: UserPreferencesReader,
        private val clock: Clock,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) {
        fun chartPreferences(): Flow<VitalsChartPreferences> =
            settingsRepo.userPreferences.map { it.toChartPreferences() }.distinctUntilChanged()

        fun history(
            selectedDate: LocalDate,
            rangeDays: Int,
            scoringZone: ZoneId,
        ): Flow<VitalsHistory> {
            val window =
                resolveVitalsRangeWindow(
                    rangeDays = rangeDays,
                    selectedDate = selectedDate,
                    scoringZone = scoringZone,
                    today = LocalDate.now(clock.withZone(scoringZone)),
                )
            val latestFlow =
                if (window.isToday) {
                    dailySummaryRepository.observeSince(window.selectedMidnightMs).map { it.firstOrNull() }
                } else {
                    dailySummaryRepository.observeByDate(window.selectedMidnightMs)
                }
            return combine(latestFlow, dailySummaryRepository.observeSince(window.fromMs)) { latest, summaries ->
                VitalsHistory(window = window, latestSummary = latest, summaries = summaries)
            }
        }

        fun dayInputs(selectedDate: Flow<LocalDate>): Flow<VitalsDayInputs> =
            combine(
                settingsRepo.userPreferences,
                selectedDate.observeDated(dailyMetricsRepository::observeByDate),
                selectedDate.observeDated(bodyTemperatureBaselineProvider::observeBaseline),
                ::VitalsDayInputs,
            ).distinctUntilChanged()
                .flowOn(ioDispatcher)

        /** Starts each day with no value, so the screen doesn't wait for the first one. */
        @OptIn(ExperimentalCoroutinesApi::class)
        private fun <T> Flow<LocalDate>.observeDated(observe: (LocalDate) -> Flow<T?>): Flow<Dated<T>> =
            flatMapLatest { date ->
                observe(date)
                    .map { Dated(date, it) }
                    .onStart { emit(Dated(date, null)) }
            }.distinctUntilChanged()
                .flowOn(ioDispatcher)
    }

private fun UserPreferences.toChartPreferences() =
    VitalsChartPreferences(
        scoringZone = scoringZone(),
        unitSystem = unitSystem,
        rhrBaselineOverride = rhrBaselineOverride,
        hrvBaselineOverride = hrvBaselineOverride,
        rhrOptimalThreshold = rhrOptimalThreshold,
        rhrWarningThreshold = rhrWarningThreshold,
        hrvOptimalThreshold = hrvOptimalThreshold,
        hrvWarningThreshold = hrvWarningThreshold,
    )

internal fun resolveVitalsRangeWindow(
    rangeDays: Int,
    selectedDate: LocalDate,
    scoringZone: ZoneId,
    today: LocalDate,
): VitalsRangeWindow {
    val startDate = selectedDate.minusDays(rangeDays.toLong() - 1)
    return VitalsRangeWindow(
        fromMs = startDate.atStartOfDay(scoringZone).toInstant().toEpochMilli(),
        startDate = startDate,
        selectedMidnightMs = selectedDate.atStartOfDay(scoringZone).toInstant().toEpochMilli(),
        isToday = selectedDate == today,
    )
}
