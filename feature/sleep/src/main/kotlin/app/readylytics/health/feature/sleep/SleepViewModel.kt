package app.readylytics.health.feature.sleep

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.readylytics.health.core.model.di.DefaultDispatcher
import app.readylytics.health.core.model.domain.date.SelectedDateStore
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.sleep.SleepLayoutRepository
import app.readylytics.health.core.model.domain.sync.ForegroundSyncGateway
import app.readylytics.health.core.scoring.domain.dashboard.BuildMetricHistoriesUseCase
import app.readylytics.health.core.scoring.domain.scoring.CircadianConsistencyRepository
import app.readylytics.health.core.scoring.domain.scoring.CircadianConsistencyResult
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.components.metriccard.toCardHistories
import app.readylytics.health.feature.sleep.usecase.ObserveSleepDayUseCase
import app.readylytics.health.feature.sleep.usecase.SleepDay
import app.readylytics.health.feature.sleep.usecase.SleepDayRequest
import app.readylytics.health.feature.sleep.usecase.toSleepScoringPrefs
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject
import kotlin.math.roundToInt

@HiltViewModel
class SleepViewModel
    @Inject
    constructor(
        private val observeSleepDay: ObserveSleepDayUseCase,
        private val buildMetricHistories: BuildMetricHistoriesUseCase,
        private val circadianRepository: CircadianConsistencyRepository,
        sleepLayoutRepository: SleepLayoutRepository,
        private val settingsRepo: UserPreferencesReader,
        private val selectedDateRepository: SelectedDateStore,
        private val foregroundSyncController: ForegroundSyncGateway,
        @param:DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        /** Edit mode, order, visibility and display mode of the cards and charts. */
        val layout = SleepLayoutDelegate(sleepLayoutRepository, viewModelScope)

        private val selectedTrendRangeFlow = MutableStateFlow(TimeRange.SEVEN_DAYS)

        private val sleepScoringPrefsFlow =
            settingsRepo.userPreferences
                .map { it.toSleepScoringPrefs() }
                .distinctUntilChanged()

        @OptIn(ExperimentalCoroutinesApi::class)
        val circadianConsistencyFlow =
            selectedDateRepository.selectedDate
                .flatMapLatest { date ->
                    circadianRepository.resultFor(date)
                }.stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(5_000),
                    initialValue = CircadianConsistencyResult.Calibrating,
                )

        @OptIn(ExperimentalCoroutinesApi::class)
        private val contentStateFlow =
            combine(
                selectedDateRepository.selectedDate,
                selectedTrendRangeFlow,
                sleepScoringPrefsFlow,
            ) { date, range, prefs -> range to SleepDayRequest(date, trendDayCount = range.days, prefs = prefs) }
                .flatMapLatest { (range, request) ->
                    combine(observeSleepDay(request), settingsRepo.userPreferences) { day, preferences ->
                        val histories = buildMetricHistories(request.date, day.recentSummaries, preferences)
                        day.toUiState(request, range).copy(cardHistories = histories.toCardHistories())
                    }.distinctUntilChanged()
                }.flowOn(defaultDispatcher)

        val uiState: StateFlow<SleepUiState> =
            combine(
                contentStateFlow,
                foregroundSyncController.isSyncing,
                layout.layoutStateFlow,
            ) { state, syncing, layoutState ->
                val hasHistoricalData = state.trendStartOffsetPoints.any { it.value != null }
                state.copy(
                    isLoading = syncing && !hasHistoricalData,
                    isRefreshing = syncing,
                    sleepTopCardConfigurations = layoutState.sleepTopCardConfigurations,
                    isManagingSleepTopCards = layoutState.isManagingSleepTopCards,
                    sleepChartConfigurations = layoutState.sleepChartConfigurations,
                    isManagingSleepCharts = layoutState.isManagingSleepCharts,
                    sleepMetricCardConfigurations = layoutState.sleepMetricCardConfigurations,
                    isManagingSleepMetricCards = layoutState.isManagingSleepMetricCards,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue =
                    SleepUiState(
                        selectedDate = selectedDateRepository.selectedDate.value,
                        isLoading = true,
                    ),
            )

        val earliestDate: StateFlow<LocalDate?> =
            selectedDateRepository.earliestDate
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(5_000),
                    initialValue = null,
                )

        fun onDateSelected(date: LocalDate) {
            viewModelScope.launch {
                selectedDateRepository.updateSelectedDate(date)
            }
        }

        fun onPreviousDay() {
            viewModelScope.launch {
                selectedDateRepository.selectPreviousDay()
            }
        }

        fun onNextDay() {
            viewModelScope.launch {
                selectedDateRepository.selectNextDay()
            }
        }

        fun onTrendRangeSelected(range: TimeRange) {
            selectedTrendRangeFlow.value = range
        }
    }

private fun SleepDay.toUiState(
    request: SleepDayRequest,
    range: TimeRange,
): SleepUiState {
    val prefs = request.prefs
    val trend =
        buildSleepTrendData(
            trendDays = trendDays,
            range = range,
            rangeStart = request.trendStart,
            scoringZoneId = prefs.scoringZoneId,
        )
    return SleepUiState(
        latestSummary = summary,
        latestMetrics = metrics,
        latestSession = night.session,
        stageTimeline = night.stages,
        selectedDate = request.date,
        selectedTrendRange = range,
        trendStartOffsetPoints = trend.startOffsetPoints,
        trendDurationSpanPoints = trend.durationSpanPoints,
        trendActualDurationPoints = trend.actualDurationPoints,
        trendDays = trend.trendDays,
        trendRangeStartMs = request.startOfDayMs(request.trendStart),
        trendScoringZoneId = prefs.scoringZoneId,
        trendStartOffsetSummary = trend.startOffsetSummary,
        trendDurationSpanSummary = trend.durationSpanSummary,
        trendActualDurationSummary = trend.actualDurationSummary,
        goalSleepHours = prefs.goalSleepHours,
        rhrOptimalThreshold = prefs.rhrOptimalThreshold,
        rhrWarningThreshold = prefs.rhrWarningThreshold,
        sleepTimeGaugeData =
            buildSleepTimeGaugeData(
                session = night.session,
                summary = summary,
                goalSleepHours = prefs.goalSleepHours,
            ),
        yesterdaySleepScoreRounded =
            recentSummaries
                .firstOrNull { it.date == request.date.minusDays(1) }
                ?.sleepScore
                ?.roundToInt(),
        sleepHrSamples = night.heartRate.points,
        sleepHrResolution = night.heartRate.resolution,
        sleepHrvSamples = night.hrvSamples,
    )
}
