package app.readylytics.health.feature.vitals.overview

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.readylytics.health.core.model.di.IoDispatcher
import app.readylytics.health.core.model.domain.date.SelectedDateStore
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.preferences.scoringZone
import app.readylytics.health.core.model.domain.repository.HealthConnectPermissionChecker
import app.readylytics.health.core.model.domain.sync.ForegroundSyncGateway
import app.readylytics.health.core.model.domain.vitals.VitalsLayoutRepository
import app.readylytics.health.core.scoring.domain.dashboard.BuildMetricHistoriesUseCase
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.components.metriccard.toCardHistories
import app.readylytics.health.feature.vitals.usecase.ObserveVitalsOverviewUseCase
import app.readylytics.health.feature.vitals.usecase.VitalsChartPreferences
import app.readylytics.health.feature.vitals.usecase.VitalsHistory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

private data class VitalsSelection(
    val range: TimeRange,
    val date: LocalDate,
)

private data class VitalsContentState(
    val latestSummary: DailySummary?,
    /** The stored summaries of the chart range, which always covers the card charts. */
    val summaries: List<DailySummary>,
    val chartSeries: VitalsChartSeries,
    val selection: VitalsSelection,
    val rangeStartMs: Long,
)

@HiltViewModel
class VitalsViewModel
    @Inject
    constructor(
        private val observeVitalsOverview: ObserveVitalsOverviewUseCase,
        private val buildMetricHistories: BuildMetricHistoriesUseCase,
        private val selectedDateRepository: SelectedDateStore,
        private val foregroundSyncController: ForegroundSyncGateway,
        private val savedStateHandle: SavedStateHandle,
        vitalsLayoutRepository: VitalsLayoutRepository,
        permissionChecker: HealthConnectPermissionChecker,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        /** Edit mode, order, visibility and display mode of the cards and charts. */
        val layout: VitalsLayoutDelegate =
            VitalsLayoutDelegate(
                vitalsLayoutRepository = vitalsLayoutRepository,
                permissionChecker = permissionChecker,
                scope = viewModelScope,
                currentState = { uiState.value },
            )

        private val _selectedRange =
            MutableStateFlow(
                savedStateHandle.get<TimeRange>("selectedRange") ?: TimeRange.SEVEN_DAYS,
            )
        val selectedRange: StateFlow<TimeRange> = _selectedRange.asStateFlow()

        private val selectionFlow =
            combine(_selectedRange, selectedDateRepository.selectedDate, ::VitalsSelection)
                .distinctUntilChanged()

        @OptIn(ExperimentalCoroutinesApi::class)
        private val contentFlow =
            combine(selectionFlow, observeVitalsOverview.chartPreferences()) { selection, chartPrefs ->
                selection to chartPrefs
            }.flatMapLatest { (selection, chartPrefs) ->
                observeVitalsOverview
                    .history(selection.date, selection.range.days, chartPrefs.scoringZone)
                    .map { history -> history.toContentState(selection, chartPrefs) }
                    .distinctUntilChanged()
            }.flowOn(ioDispatcher)
                .shareIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(5_000),
                    replay = 1,
                )

        val uiState: StateFlow<VitalsUiState> =
            // isLoading now means "true first-load, no data yet" (skeleton). isRefreshing tracks
            // every sync regardless of data presence, and only gates the date-switcher (see
            // VitalsScreen). Mirrors DashboardViewModel's isComputingMetrics/isRefreshing split.
            // The "no data yet" signal is based on whether the trend charts have any real
            // historical point loaded, not on whether the *selected day's* summary exists --
            // latestSummary is scoped to the selected date, so on the first sync of a new day
            // (before today's summary is computed) it is null even though 7-90 days of unchanged
            // chart history are already loaded. Checking chart history instead avoids flashing the
            // skeleton and tearing down/rebuilding the Vico charts once per day.
            combine(
                contentFlow,
                observeVitalsOverview.dayInputs(selectedDateRepository.selectedDate),
                foregroundSyncController.isSyncing,
                layout.cardStateFlow,
                layout.chartStateFlow,
            ) { content, inputs, isSyncing, cardState, chartState ->
                val bodyTempBaseline = inputs.bodyTemperatureBaseline.valueFor(content.selection.date)
                VitalsUiState(
                    latestSummary = content.latestSummary,
                    chartSeries = content.chartSeries,
                    presentation =
                        buildVitalsPresentationState(
                            metrics = inputs.metrics.valueFor(content.selection.date),
                            summary = content.latestSummary,
                            prefs = inputs.preferences,
                            bodyTemperatureBaselineCelsius = bodyTempBaseline,
                        ),
                    cardHistories =
                        buildMetricHistories(
                            content.selection.date,
                            content.summaries,
                            inputs.preferences,
                            bodyTempBaseline,
                        ).toCardHistories(),
                    selectedRange = content.selection.range,
                    selectedDate = content.selection.date,
                    rangeStartMs = content.rangeStartMs,
                    isLoading = isSyncing && !content.chartSeries.hasAnyReading(),
                    isRefreshing = isSyncing,
                    vitalsCardConfigurations =
                        cardState.pendingConfiguration ?: cardState.cardConfigurations,
                    isManagingVitalsCards = cardState.isManagingCards,
                    vitalsChartConfigurations =
                        chartState.pendingConfiguration ?: chartState.chartConfigurations,
                    isManagingVitalsCharts = chartState.isManagingCharts,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue =
                    VitalsUiState(
                        selectedDate = selectedDateRepository.selectedDate.value,
                        rangeStartMs = 0L,
                        isLoading = true,
                    ),
            )

        fun onRangeSelected(range: TimeRange) {
            _selectedRange.value = range
            savedStateHandle["selectedRange"] = range
        }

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
    }

private fun VitalsHistory.toContentState(
    selection: VitalsSelection,
    chartPrefs: VitalsChartPreferences,
) = VitalsContentState(
    latestSummary = latestSummary,
    summaries = summaries,
    chartSeries =
        buildVitalsChartSeries(
            summaries,
            window.startDate,
            selection.range,
            chartPrefs.unitSystem,
            rhrBaselineOverride = chartPrefs.rhrBaselineOverride,
            hrvBaselineOverride = chartPrefs.hrvBaselineOverride,
            rhrOptimalThreshold = chartPrefs.rhrOptimalThreshold,
            rhrWarningThreshold = chartPrefs.rhrWarningThreshold,
            hrvOptimalThreshold = chartPrefs.hrvOptimalThreshold,
            hrvWarningThreshold = chartPrefs.hrvWarningThreshold,
            endDate = selection.date,
        ),
    selection = selection,
    rangeStartMs = window.fromMs,
)

private fun VitalsChartSeries.hasAnyReading(): Boolean =
    listOf(hrv, rhr, spo2, bodyTemp).any { points -> points.any { it.value != null } }
