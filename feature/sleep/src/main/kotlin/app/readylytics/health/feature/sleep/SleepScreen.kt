package app.readylytics.health.feature.sleep

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.sleep.SleepChartConfiguration
import app.readylytics.health.core.model.domain.sleep.SleepChartId
import app.readylytics.health.core.model.domain.sleep.SleepMetricCardConfiguration
import app.readylytics.health.core.model.domain.sleep.SleepMetricCardId
import app.readylytics.health.core.model.domain.sleep.SleepTopCardConfiguration
import app.readylytics.health.core.model.domain.sleep.SleepTopCardId
import app.readylytics.health.core.scoring.domain.scoring.CircadianConsistencyResult
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.components.CustomizeButton
import app.readylytics.health.core.ui.components.EditModeToolbar
import app.readylytics.health.core.ui.components.StatusLegend
import app.readylytics.health.core.ui.components.rememberManageLayoutState
import app.readylytics.health.core.ui.dashboard.DateSwitcher
import app.readylytics.health.feature.sleep.overview.SleepManagementBottomSheet
import java.time.LocalDate

@Composable
fun SleepRoute(viewModel: SleepViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val circadian by viewModel.circadianConsistencyFlow.collectAsStateWithLifecycle()
    val earliestDate by viewModel.earliestDate.collectAsStateWithLifecycle()

    SleepScreen(
        uiState = uiState,
        circadianConsistency = circadian,
        onPreviousDay = viewModel::onPreviousDay,
        onNextDay = viewModel::onNextDay,
        onDateSelected = viewModel::onDateSelected,
        onTrendRangeSelected = viewModel::onTrendRangeSelected,
        earliestDate = earliestDate,
        layoutCallbacks = remember(viewModel) { SleepLayoutCallbacks.of(viewModel.layout) },
    )
}

/** What the user can do while customizing the Sleep tab. */
@Immutable
data class SleepLayoutCallbacks(
    val onToggleManagement: () -> Unit = {},
    val onCancelManagement: () -> Unit = {},
    val onResetToDefaults: () -> Unit = {},
    val onToggleTopCardVisibility: (SleepTopCardId, Boolean) -> Unit = { _, _ -> },
    val onReorderTopCards: (List<SleepTopCardConfiguration>) -> Unit = {},
    val onTopCardDisplayModeChanged: (SleepTopCardId, DashboardCardDisplayMode?) -> Unit = { _, _ -> },
    val onToggleChartVisibility: (SleepChartId, Boolean) -> Unit = { _, _ -> },
    val onReorderCharts: (List<SleepChartConfiguration>) -> Unit = {},
    val onToggleMetricCardVisibility: (SleepMetricCardId, Boolean) -> Unit = { _, _ -> },
    val onReorderMetricCards: (List<SleepMetricCardConfiguration>) -> Unit = {},
    val onMetricCardDisplayModeChanged: (SleepMetricCardId, DashboardCardDisplayMode?) -> Unit = { _, _ -> },
) {
    companion object {
        fun of(layout: SleepLayoutDelegate) =
            SleepLayoutCallbacks(
                onToggleManagement = layout::toggleSleepLayoutManagement,
                onCancelManagement = layout::onCancelSleepLayoutManagement,
                onResetToDefaults = layout::onResetSleepLayoutToDefaults,
                onToggleTopCardVisibility = layout::onToggleSleepTopCardVisibility,
                onReorderTopCards = layout::onReorderSleepTopCards,
                onTopCardDisplayModeChanged = { id, mode -> layout.onDisplayModeChanged(topCardId = id, mode = mode) },
                onToggleChartVisibility = layout::onToggleSleepChartVisibility,
                onReorderCharts = layout::onReorderSleepCharts,
                onToggleMetricCardVisibility = layout::onToggleSleepMetricCardVisibility,
                onReorderMetricCards = layout::onReorderSleepMetricCards,
                onMetricCardDisplayModeChanged = { id, mode ->
                    layout.onDisplayModeChanged(metricCardId = id, mode = mode)
                },
            )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepScreen(
    uiState: SleepUiState,
    circadianConsistency: CircadianConsistencyResult,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    modifier: Modifier = Modifier,
    onDateSelected: (LocalDate) -> Unit = {},
    onTrendRangeSelected: (TimeRange) -> Unit = {},
    earliestDate: LocalDate? = null,
    layoutCallbacks: SleepLayoutCallbacks = SleepLayoutCallbacks(),
) {
    val scrollState = rememberScrollState()
    val manageState = rememberManageLayoutState()

    Box(modifier = modifier.fillMaxSize()) {
        if (manageState.isManageOpen) {
            SleepManagementBottomSheet(
                topCardConfigurations = uiState.sleepTopCardConfigurations,
                chartConfigurations = uiState.sleepChartConfigurations,
                metricCardConfigurations = uiState.sleepMetricCardConfigurations,
                onTopCardVisibilityChanged = layoutCallbacks.onToggleTopCardVisibility,
                onChartVisibilityChanged = layoutCallbacks.onToggleChartVisibility,
                onMetricCardVisibilityChanged = layoutCallbacks.onToggleMetricCardVisibility,
                onTopCardDisplayModeChanged = layoutCallbacks.onTopCardDisplayModeChanged,
                onMetricCardDisplayModeChanged = layoutCallbacks.onMetricCardDisplayModeChanged,
                onResetToDefaults = layoutCallbacks.onResetToDefaults,
                onDismiss = manageState.closeManage,
                sheetState = manageState.sheetState,
            )
        }

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(top = MaterialTheme.spacing.pageTop, bottom = MaterialTheme.spacing.pageBottom),
        ) {
            DateSwitcher(
                selectedDate = uiState.selectedDate,
                onPreviousDay = onPreviousDay,
                onNextDay = onNextDay,
                onDateSelected = onDateSelected,
                earliestDate = earliestDate,
                modifier = Modifier.fillMaxWidth().padding(horizontal = MaterialTheme.spacing.pageHorizontal),
            )
            Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGap))

            SleepTopCardSection(uiState, layoutCallbacks)
            SleepTrendSection(uiState, scrollState, onTrendRangeSelected, layoutCallbacks)
            SleepMetricSection(uiState, circadianConsistency, layoutCallbacks)

            Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGap))
            StatusLegend()

            if (!uiState.isManagingSleepLayout) {
                CustomizeButton(
                    onClick = layoutCallbacks.onToggleManagement,
                    modifier = Modifier.padding(horizontal = MaterialTheme.spacing.pageHorizontal),
                )
            }
        }

        EditModeToolbar(
            isVisible = uiState.isManagingSleepLayout,
            onDoneClick = layoutCallbacks.onToggleManagement,
            onCancelClick = layoutCallbacks.onCancelManagement,
            onManageClick = manageState.openManage,
            modifier = Modifier.align(Alignment.BottomCenter).padding(MaterialTheme.spacing.pageHorizontal),
        )
    }
}
