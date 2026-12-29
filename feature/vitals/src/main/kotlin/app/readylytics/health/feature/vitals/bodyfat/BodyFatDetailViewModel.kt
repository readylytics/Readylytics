package app.readylytics.health.feature.vitals.bodyfat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.readylytics.health.core.model.data.preferences.UnitSystem
import app.readylytics.health.core.model.di.IoDispatcher
import app.readylytics.health.core.model.domain.date.SelectedDateStore
import app.readylytics.health.core.model.domain.display.MetricFormatter
import app.readylytics.health.core.model.domain.model.BodyCompositionAssessment
import app.readylytics.health.core.model.domain.model.BodyFatRecord
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.model.domain.model.WeightRecord
import app.readylytics.health.core.model.domain.model.ZoneBand
import app.readylytics.health.core.model.domain.model.bodyFatZoneBands
import app.readylytics.health.core.model.domain.model.toMetricStatus
import app.readylytics.health.core.model.domain.preferences.Gender
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.repository.BodyFatRepository
import app.readylytics.health.core.model.domain.repository.WeightRepository
import app.readylytics.health.core.model.domain.util.UnitConverter
import app.readylytics.health.core.scoring.domain.calculation.HealthMetricsCalculator
import app.readylytics.health.core.scoring.domain.calculation.averageByDay
import app.readylytics.health.core.ui.common.BodyFatHistoryItem
import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.common.PeriodAverageSummary
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.common.UiText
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

data class BodyFatDetailUiState(
    val latestBodyFat: Float? = null,
    val latestDate: LocalDate? = null,
    val gender: Gender? = null,
    val referenceAxisMinimum: Float = 0f,
    val referenceAxisMaximum: Float = 0f,
    val referenceMidpoint: Float = 0f,
    val chartZoneBands: List<ZoneBand> = emptyList(),
    val bodyFatStatus: MetricStatus? = null,
    val averageBodyFat: Float? = null,
    val selectedRange: TimeRange = TimeRange.SEVEN_DAYS,
    val dailyBodyFat: List<DailyDataPoint> = emptyList(),
    val rangeStartMs: Long = 0,
    val periodSummary: PeriodAverageSummary? = null,
    val bodyFatDisplay: String? = null,
    val historyItems: List<BodyFatHistoryItem> = emptyList(),
    val currentPage: Int = 1,
    val totalPages: Int = 1,
    val isLoading: Boolean = true,
    val deltaBodyFatDisplay: UiText? = null,
)

@HiltViewModel
class BodyFatDetailViewModel
    @Inject
    constructor(
        private val bodyFatRepository: BodyFatRepository,
        private val weightRepository: WeightRepository,
        private val settingsRepo: UserPreferencesReader,
        private val selectedDateRepository: SelectedDateStore,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        private val selectedRangeFlow = MutableStateFlow(TimeRange.SEVEN_DAYS)
        private val currentPageFlow = MutableStateFlow(1)

        val uiState: StateFlow<BodyFatDetailUiState> =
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
                    initialValue = BodyFatDetailUiState(),
                )

        private suspend fun buildState(request: MeasurementDetailRequest): BodyFatDetailUiState {
            val prefs = request.prefs
            val records = bodyFatRepository.getByDateRange(request.startMs, request.endMs)
            val latest = bodyFatRepository.getLatest()
            val previous = latest?.let { bodyFatRepository.getPrevious(it.time.toEpochMilli()) }
            val weights = weightRepository.getByDateRange(request.startMs, request.endMs)
            val page =
                HistoryPage.of(
                    requested = request.page,
                    recordCount = bodyFatRepository.countByDateRange(request.startMs, request.endMs),
                )
            val pagedRecords =
                bodyFatRepository.getByDateRangePaged(request.startMs, request.endMs, HistoryPage.SIZE, page.offset)
            val trend =
                averageByDay(
                    records = records,
                    startDate = request.startDate,
                    zoneId = request.zoneId,
                    time = { it.time },
                    value = { it.bodyFatPercent.toDouble() },
                ).toTrend(request, valueDecimalPlaces = 1)
            val latestAssessment = latest?.let { prefs.assess(it) }
            val reference =
                latestAssessment?.reference
                    ?: BodyCompositionAssessment.bodyFatReference(
                        physiologyProfile = prefs.physiologyProfile,
                        gender = prefs.gender,
                    )

            return BodyFatDetailUiState(
                latestBodyFat = latest?.bodyFatPercent,
                latestDate = latest?.time?.atZone(request.zoneId)?.toLocalDate(),
                gender = prefs.gender,
                referenceAxisMinimum = reference.axisMinimum,
                referenceAxisMaximum = reference.axisMaximum,
                referenceMidpoint = reference.referenceMidpoint,
                chartZoneBands = bodyFatZoneBands(prefs.physiologyProfile, prefs.gender),
                bodyFatStatus = latestAssessment?.status?.toMetricStatus(),
                averageBodyFat =
                    records
                        .takeIf { it.isNotEmpty() }
                        ?.let { all -> all.map { it.bodyFatPercent }.average().toFloat() },
                selectedRange = request.range,
                dailyBodyFat = trend.points,
                rangeStartMs = request.startMs,
                periodSummary = trend.summary,
                bodyFatDisplay = latest?.let { MetricFormatter.formatBodyFatNumericOnly(it.bodyFatPercent) },
                historyItems = buildBodyFatHistory(pagedRecords, weights, request),
                currentPage = page.number,
                totalPages = page.total,
                isLoading = false,
                deltaBodyFatDisplay =
                    if (latest != null && previous != null) bodyFatChange(latest, previous) else null,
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

private fun UserPreferences.assess(record: BodyFatRecord) =
    BodyCompositionAssessment.assessBodyFat(
        bodyFatPercent = record.bodyFatPercent,
        physiologyProfile = physiologyProfile,
        gender = gender,
    )

private fun bodyFatChange(
    latest: BodyFatRecord,
    previous: BodyFatRecord,
): UiText {
    val difference = latest.bodyFatPercent - previous.bodyFatPercent
    return changeSincePrevious(
        difference = difference,
        amount = " ${MetricFormatter.formatBodyFatNumericOnly(abs(difference))}",
        unitRes = CoreUiR.string.unit_percent,
    )
}

/** Lean mass uses the last weight reading of the same day, and is left out when there is none. */
private fun buildBodyFatHistory(
    pagedRecords: List<BodyFatRecord>,
    weights: List<WeightRecord>,
    request: MeasurementDetailRequest,
): List<BodyFatHistoryItem> {
    val prefs = request.prefs
    val weightByDay =
        weights
            .groupBy { it.time.atZone(request.zoneId).toLocalDate() }
            .mapValues { (_, dayRecords) -> dayRecords.maxBy { it.time } }
    return pagedRecords.map { record ->
        val leanMassKg =
            weightByDay[record.time.atZone(request.zoneId).toLocalDate()]
                ?.let { HealthMetricsCalculator.calculateLeanMassKg(it.weightKg, record.bodyFatPercent) }
        val assessment = prefs.assess(record)
        BodyFatHistoryItem(
            timestampMs = record.time.toEpochMilli(),
            bodyFatPercent = record.bodyFatPercent,
            leanMassDisplay =
                leanMassKg?.let {
                    if (prefs.unitSystem == UnitSystem.METRIC) it else it * UnitConverter.KG_TO_LBS
                },
            unitSystem = prefs.unitSystem,
            status = assessment.status.toMetricStatus(),
            category = assessment.category,
        )
    }
}
