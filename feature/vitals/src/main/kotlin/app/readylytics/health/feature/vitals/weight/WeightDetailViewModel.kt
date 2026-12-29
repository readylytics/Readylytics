package app.readylytics.health.feature.vitals.weight

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.readylytics.health.core.model.data.preferences.UnitSystem
import app.readylytics.health.core.model.di.IoDispatcher
import app.readylytics.health.core.model.domain.date.SelectedDateStore
import app.readylytics.health.core.model.domain.display.MetricFormatter
import app.readylytics.health.core.model.domain.model.BodyCompositionAssessment
import app.readylytics.health.core.model.domain.model.WeightRecord
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.repository.WeightRepository
import app.readylytics.health.core.model.domain.util.UnitConverter
import app.readylytics.health.core.scoring.domain.calculation.HealthMetricsCalculator
import app.readylytics.health.core.scoring.domain.calculation.averageByDay
import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.common.PeriodAverageSummary
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.common.UiText
import app.readylytics.health.core.ui.common.WeightHistoryItem
import app.readylytics.health.feature.vitals.common.HistoryPage
import app.readylytics.health.feature.vitals.common.MeasurementDetailRequest
import app.readylytics.health.feature.vitals.common.changeSincePrevious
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
import kotlin.math.abs
import app.readylytics.health.core.ui.R as CoreUiR

data class WeightDetailUiState(
    val latestWeight: Float? = null,
    val latestDate: LocalDate? = null,
    val bmi: Float? = null,
    val heightCm: Float? = null,
    val averageWeight: Float? = null,
    val selectedRange: TimeRange = TimeRange.SEVEN_DAYS,
    val dailyWeights: List<DailyDataPoint> = emptyList(),
    val rangeStartMs: Long = 0,
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val periodSummary: PeriodAverageSummary? = null,
    val weightDisplay: String? = null,
    val bmiDisplay: String? = null,
    val historyItems: List<WeightHistoryItem> = emptyList(),
    val currentPage: Int = 1,
    val totalPages: Int = 1,
    val isLoading: Boolean = true,
    val deltaWeightDisplay: UiText? = null,
)

@HiltViewModel
class WeightDetailViewModel
    @Inject
    constructor(
        private val weightRepository: WeightRepository,
        private val settingsRepo: UserPreferencesReader,
        private val selectedDateRepository: SelectedDateStore,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        private val selectedRangeFlow = MutableStateFlow(TimeRange.SEVEN_DAYS)
        private val currentPageFlow = MutableStateFlow(1)

        val uiState: StateFlow<WeightDetailUiState> =
            combine(
                selectedRangeFlow,
                selectedDateRepository.selectedDate,
                currentPageFlow,
                settingsRepo.userPreferences,
            ) { range, selectedDate, page, userPrefs ->
                MeasurementDetailRequest(range, selectedDate, page, userPrefs)
            }.scan(null as MeasurementDetailRequest?) { prev, current ->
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
                    initialValue = WeightDetailUiState(),
                )

        private suspend fun buildState(request: MeasurementDetailRequest): WeightDetailUiState {
            val prefs = request.prefs
            val records = weightRepository.getByDateRange(request.startMs, request.endMs)
            val latest = weightRepository.getLatest()
            val previous = latest?.let { weightRepository.getPrevious(it.time.toEpochMilli()) }
            val page =
                HistoryPage.of(
                    requested = request.page,
                    recordCount = weightRepository.countByDateRange(request.startMs, request.endMs),
                )
            val pagedRecords =
                weightRepository.getByDateRangePaged(request.startMs, request.endMs, HistoryPage.SIZE, page.offset)
            val trend =
                averageByDay(
                    records = records,
                    startDate = request.startDate,
                    zoneId = request.zoneId,
                    time = { it.time },
                    value = { it.weightKg.toDouble() },
                ).toTrend(request, valueDecimalPlaces = 1, toDisplayUnit = prefs::toDisplayWeight)
            val bmi = latest?.let { prefs.bmiFor(it) }

            return WeightDetailUiState(
                latestWeight = latest?.let { prefs.toDisplayWeight(it.weightKg) },
                latestDate = latest?.time?.atZone(request.zoneId)?.toLocalDate(),
                bmi = bmi,
                heightCm = prefs.heightCm,
                averageWeight =
                    records
                        .takeIf { it.isNotEmpty() }
                        ?.let { all -> prefs.toDisplayWeight(all.map { it.weightKg }.average().toFloat()) },
                selectedRange = request.range,
                dailyWeights = trend.points,
                rangeStartMs = request.startMs,
                unitSystem = prefs.unitSystem,
                periodSummary = trend.summary,
                weightDisplay =
                    latest?.let { MetricFormatter.formatWeightNumericOnly(it.weightKg, prefs.unitSystem) },
                bmiDisplay = bmi?.let { MetricFormatter.formatBmi(it) },
                historyItems = buildWeightHistory(pagedRecords, records, prefs),
                currentPage = page.number,
                totalPages = page.total,
                isLoading = false,
                deltaWeightDisplay =
                    if (latest != null && previous != null) weightChange(latest, previous, prefs) else null,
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

private fun UserPreferences.toDisplayWeight(kg: Float): Float =
    if (unitSystem == UnitSystem.METRIC) kg else kg * UnitConverter.KG_TO_LBS

private fun UserPreferences.bmiFor(record: WeightRecord): Float? =
    heightCm?.let { HealthMetricsCalculator.calculateBmi(record.weightKg, it) }

private fun weightChange(
    latest: WeightRecord,
    previous: WeightRecord,
    prefs: UserPreferences,
): UiText {
    val differenceKg = latest.weightKg - previous.weightKg
    return changeSincePrevious(
        difference = differenceKg,
        amount = " ${MetricFormatter.formatWeightNumericOnly(abs(differenceKg), prefs.unitSystem)} ",
        unitRes = if (prefs.unitSystem == UnitSystem.METRIC) CoreUiR.string.unit_kg else CoreUiR.string.unit_lbs,
    )
}

/**
 * [allRecords] is the full range, not just the page: the first record of a page may be compared with a
 * record on a previous (older) page.
 */
private fun buildWeightHistory(
    pagedRecords: List<WeightRecord>,
    allRecords: List<WeightRecord>,
    prefs: UserPreferences,
): List<WeightHistoryItem> {
    val recordsAscending = allRecords.sortedBy { it.time }
    val previousById =
        recordsAscending
            .mapIndexed { index, record -> record.id to recordsAscending.getOrNull(index - 1) }
            .toMap()
    return pagedRecords.map { record ->
        val deltaKg = previousById[record.id]?.let { record.weightKg - it.weightKg }
        val bmiAssessment = prefs.bmiFor(record)?.let(BodyCompositionAssessment::assessBmi)
        WeightHistoryItem(
            timestampMs = record.time.toEpochMilli(),
            weightDisplay = prefs.toDisplayWeight(record.weightKg),
            deltaDisplay = deltaKg?.let(prefs::toDisplayWeight),
            unitSystem = prefs.unitSystem,
            bmiStatus = bmiAssessment?.status,
            bmiCategory = bmiAssessment?.category,
        )
    }
}
