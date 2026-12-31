package app.readylytics.health.feature.vitals.overview

import androidx.compose.runtime.Immutable
import app.readylytics.health.core.model.domain.dashboard.CardConfiguration
import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.vitals.VitalsChartConfiguration
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricHistory
import java.time.LocalDate

@Immutable
data class VitalsUiState(
    val latestSummary: DailySummary? = null,
    val chartSeries: VitalsChartSeries = VitalsChartSeries(emptyList(), emptyList(), emptyList(), emptyList()),
    val presentation: VitalsPresentationState = VitalsPresentationState.empty(),
    val cardHistories: Map<CardId, UniversalMetricHistory> = emptyMap(),
    val selectedRange: TimeRange = TimeRange.SEVEN_DAYS,
    val selectedDate: LocalDate,
    val rangeStartMs: Long,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val vitalsCardConfigurations: List<CardConfiguration> = emptyList(),
    val isManagingVitalsCards: Boolean = false,
    val vitalsChartConfigurations: List<VitalsChartConfiguration> = emptyList(),
    val isManagingVitalsCharts: Boolean = false,
) {
    val isManagingVitalsLayout: Boolean
        get() = isManagingVitalsCards || isManagingVitalsCharts
}
