package app.readylytics.health.feature.vitals.bloodpressure

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.readylytics.health.core.model.di.IoDispatcher
import app.readylytics.health.core.model.domain.date.SelectedDateStore
import app.readylytics.health.core.model.domain.display.MetricFormatter
import app.readylytics.health.core.model.domain.model.BloodPressureRecord
import app.readylytics.health.core.model.domain.model.BloodPressureStatus
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.repository.BloodPressureRepository
import app.readylytics.health.core.model.domain.service.HealthMetricsService
import app.readylytics.health.core.scoring.domain.calculation.averageByDay
import app.readylytics.health.core.ui.common.BloodPressureHistoryItem
import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.common.PeriodAverageSummary
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.feature.vitals.common.HistoryPage
import app.readylytics.health.feature.vitals.common.MeasurementDetailRequest
import app.readylytics.health.feature.vitals.common.MeasurementTrend
import app.readylytics.health.feature.vitals.common.toTrend
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject

data class BloodPressureDetailUiState(
    val latestSystolic: Int? = null,
    val latestDiastolic: Int? = null,
    val latestDate: LocalDate? = null,
    val selectedRange: TimeRange = TimeRange.SEVEN_DAYS,
    val dailySystolic: List<DailyDataPoint> = emptyList(),
    val dailyDiastolic: List<DailyDataPoint> = emptyList(),
    val rangeStartMs: Long = 0,
    val systolicPeriodSummary: PeriodAverageSummary? = null,
    val diastolicPeriodSummary: PeriodAverageSummary? = null,
    val bloodPressureDisplay: String? = null,
    val systolicStatus: MetricStatus = MetricStatus.CALIBRATING,
    val diastolicStatus: MetricStatus = MetricStatus.CALIBRATING,
    val bloodPressureStatus: BloodPressureStatus? = null,
    val historyItems: List<BloodPressureHistoryItem> = emptyList(),
    val currentPage: Int = 1,
    val totalPages: Int = 1,
    val isLoading: Boolean = true,
)

@HiltViewModel
class BloodPressureDetailViewModel
    @Inject
    constructor(
        private val bloodPressureRepository: BloodPressureRepository,
        private val selectedDateRepository: SelectedDateStore,
        private val settingsRepository: UserPreferencesReader,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        private val selectedRangeFlow = MutableStateFlow(TimeRange.SEVEN_DAYS)
        private val currentPageFlow = MutableStateFlow(1)
        private val healthMetricsService = HealthMetricsService()

        val uiState: StateFlow<BloodPressureDetailUiState> =
            combine(
                selectedRangeFlow,
                selectedDateRepository.selectedDate,
                currentPageFlow,
                settingsRepository.userPreferences,
            ) { range, selectedDate, page, prefs -> MeasurementDetailRequest(range, selectedDate, page, prefs) }
                .scan(null as MeasurementDetailRequest?) { prev, current ->
                    if (prev != null && !current.showsSamePeriodAs(prev)) {
                        currentPageFlow.value = 1
                        current.copy(page = 1)
                    } else {
                        current
                    }
                }.filterNotNull()
                .distinctUntilChanged()
                .map { params -> withContext(ioDispatcher) { buildState(params) } }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(5_000),
                    initialValue = BloodPressureDetailUiState(),
                )

        private suspend fun buildState(request: MeasurementDetailRequest): BloodPressureDetailUiState {
            val records = bloodPressureRepository.getByDateRange(request.startMs, request.endMs)
            val latest = bloodPressureRepository.getLatest()
            val page =
                HistoryPage.of(
                    requested = request.page,
                    recordCount = bloodPressureRepository.countByDateRange(request.startMs, request.endMs),
                )
            val pagedRecords =
                bloodPressureRepository.getByDateRangePaged(
                    request.startMs,
                    request.endMs,
                    HistoryPage.SIZE,
                    page.offset,
                )
            val systolicTrend = records.dailyTrend(request) { it.systolicMmHg }
            val diastolicTrend = records.dailyTrend(request) { it.diastolicMmHg }

            return BloodPressureDetailUiState(
                latestSystolic = latest?.systolicMmHg,
                latestDiastolic = latest?.diastolicMmHg,
                latestDate = latest?.time?.atZone(request.zoneId)?.toLocalDate(),
                selectedRange = request.range,
                dailySystolic = systolicTrend.points,
                dailyDiastolic = diastolicTrend.points,
                rangeStartMs = request.startMs,
                systolicPeriodSummary = systolicTrend.summary,
                diastolicPeriodSummary = diastolicTrend.summary,
                bloodPressureDisplay =
                    latest?.let { MetricFormatter.formatBloodPressure(it.systolicMmHg, it.diastolicMmHg) },
                systolicStatus = healthMetricsService.assessSystolic(latest?.systolicMmHg),
                diastolicStatus = healthMetricsService.assessDiastolic(latest?.diastolicMmHg),
                bloodPressureStatus =
                    latest?.let { healthMetricsService.assessBloodPressure(it.systolicMmHg, it.diastolicMmHg) },
                historyItems =
                    pagedRecords.map { record ->
                        BloodPressureHistoryItem(
                            timestampMs = record.time.toEpochMilli(),
                            systolic = record.systolicMmHg,
                            diastolic = record.diastolicMmHg,
                            status =
                                healthMetricsService.assessBloodPressure(
                                    record.systolicMmHg,
                                    record.diastolicMmHg,
                                ),
                        )
                    },
                currentPage = page.number,
                totalPages = page.total,
                isLoading = false,
            )
        }

        fun onRangeSelected(range: TimeRange) {
            selectedRangeFlow.value = range
            currentPageFlow.value = 1
        }

        fun onNextPage() {
            val current = uiState.value.currentPage
            val totalPages = uiState.value.totalPages
            if (current < totalPages) {
                currentPageFlow.value = current + 1
            }
        }

        fun onPreviousPage() {
            val current = uiState.value.currentPage
            currentPageFlow.value = maxOf(1, current - 1)
        }
    }

/** The chart keeps the exact average; only displayed readings are whole numbers. */
private fun List<BloodPressureRecord>.dailyTrend(
    request: MeasurementDetailRequest,
    mmHg: (BloodPressureRecord) -> Int,
): MeasurementTrend =
    averageByDay(
        records = this,
        startDate = request.startDate,
        zoneId = request.zoneId,
        time = { it.time },
        value = { mmHg(it).toDouble() },
    ).toTrend(request, valueDecimalPlaces = 0)
