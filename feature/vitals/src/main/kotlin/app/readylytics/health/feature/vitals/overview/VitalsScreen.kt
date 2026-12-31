package app.readylytics.health.feature.vitals.overview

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.model.domain.vitals.VitalsChartConfiguration
import app.readylytics.health.core.model.domain.vitals.VitalsChartId
import app.readylytics.health.core.ui.common.ScreenHeaderSection
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.components.CardConfigurationsList
import app.readylytics.health.core.ui.components.CardDataMap
import app.readylytics.health.core.ui.components.ChartDefaults
import app.readylytics.health.core.ui.components.CustomizeButton
import app.readylytics.health.core.ui.components.EditModeToolbar
import app.readylytics.health.core.ui.components.ReorderableCardGrid
import app.readylytics.health.core.ui.components.SectionHeader
import app.readylytics.health.core.ui.components.StatusLegend
import app.readylytics.health.core.ui.components.TimeRangeSelector
import app.readylytics.health.core.ui.components.rememberManageLayoutState
import app.readylytics.health.core.ui.dashboard.DateSwitcher
import app.readylytics.health.feature.vitals.R

@Composable
fun VitalsRoute(
    onNavigateToHrv: () -> Unit,
    onNavigateToRhr: () -> Unit,
    onNavigateToCardioFitness: () -> Unit,
    viewModel: VitalsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val earliestDate by viewModel.earliestDate.collectAsStateWithLifecycle()

    VitalsScreen(
        uiState = uiState,
        onRangeSelected = viewModel::onRangeSelected,
        onPreviousDay = viewModel::onPreviousDay,
        onNextDay = viewModel::onNextDay,
        onDateSelected = viewModel::onDateSelected,
        earliestDate = earliestDate,
        onNavigateToHrv = onNavigateToHrv,
        onNavigateToRhr = onNavigateToRhr,
        onNavigateToCardioFitness = onNavigateToCardioFitness,
        onToggleVitalsManagement = {
            viewModel.layout.toggleVitalsCardManagement()
            viewModel.layout.toggleVitalsChartManagement()
        },
        onCancelVitalsManagement = {
            viewModel.layout.onCancelVitalsCardManagement()
            viewModel.layout.onCancelVitalsChartManagement()
        },
        onToggleVitalsCardVisibility = viewModel.layout::onToggleVitalsCardVisibility,
        onReorderVitalsCards = viewModel.layout::onReorderVitalsCards,
        onVitalsCardDisplayModeChanged = viewModel.layout::onVitalsCardDisplayModeChanged,
        onToggleChartVisibility = viewModel.layout::onToggleVitalsChartVisibility,
        onReorderVitalsCharts = viewModel.layout::onReorderVitalsCharts,
        onResetVitalsToDefaults = viewModel.layout::onResetVitalsToDefaults,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongMethod")
@Composable
fun VitalsScreen(
    uiState: VitalsUiState,
    onRangeSelected: (TimeRange) -> Unit,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    onNavigateToHrv: () -> Unit,
    onNavigateToRhr: () -> Unit,
    onNavigateToCardioFitness: () -> Unit,
    modifier: Modifier = Modifier,
    onDateSelected: (java.time.LocalDate) -> Unit = {},
    earliestDate: java.time.LocalDate? = null,
    onToggleVitalsManagement: () -> Unit = {},
    onCancelVitalsManagement: () -> Unit = {},
    onManageClick: (() -> Unit)? = null,
    onToggleVitalsCardVisibility: (CardId, Boolean) -> Unit = { _, _ -> },
    onReorderVitalsCards: (List<app.readylytics.health.core.model.domain.dashboard.CardConfiguration>) -> Unit = {},
    onVitalsCardDisplayModeChanged: (CardId, DashboardCardDisplayMode) -> Unit = { _, _ -> },
    onToggleChartVisibility: (VitalsChartId, Boolean) -> Unit = { _, _ -> },
    onReorderVitalsCharts: (List<VitalsChartConfiguration>) -> Unit = {},
    onResetVitalsToDefaults: () -> Unit = {},
) {
    // Single shared scroll + zoom state so all three trend charts stay in sync.
    // Keyed on selectedRange so state resets when the user switches time ranges.
    val (chartScrollState, chartZoomState) =
        ChartDefaults.rememberChartState(
            rangeDays = uiState.selectedRange.days,
            key = "vitals-${uiState.selectedRange}",
        )
    val scrollState = rememberScrollState()
    val manageState = rememberManageLayoutState()

    val vitalsCardDataMap =
        remember(uiState.presentation, uiState.cardHistories, uiState.isManagingVitalsCards) {
            CardDataMap(
                buildVitalsCardDataMap(
                    presentation = uiState.presentation,
                    isEditing = uiState.isManagingVitalsCards,
                    histories = uiState.cardHistories,
                    onNavigateToHrv = onNavigateToHrv,
                    onNavigateToRhr = onNavigateToRhr,
                    onNavigateToCardioFitness = onNavigateToCardioFitness,
                    onVitalsCardDisplayModeChanged = onVitalsCardDisplayModeChanged,
                ),
            )
        }

    Box(modifier = modifier.fillMaxSize()) {
        if (manageState.isManageOpen) {
            VitalsManagementBottomSheet(
                cardConfigurations = uiState.vitalsCardConfigurations,
                chartConfigurations = uiState.vitalsChartConfigurations,
                onCardVisibilityChanged = onToggleVitalsCardVisibility,
                onChartVisibilityChanged = onToggleChartVisibility,
                onCardDisplayModeChanged = onVitalsCardDisplayModeChanged,
                onResetToDefaults = onResetVitalsToDefaults,
                onDismiss = manageState.closeManage,
                sheetState = manageState.sheetState,
            )
        }

        Column(modifier = modifier.fillMaxSize()) {
            // isRefreshing (not isLoading) gates the date-switcher: date navigation stays disabled for
            // the full sync duration, not just on true first-load (F1).
            ScreenHeaderSection(isLoading = uiState.isRefreshing) { isDisabled ->
                DateSwitcher(
                    selectedDate = uiState.selectedDate,
                    onPreviousDay = onPreviousDay,
                    onNextDay = onNextDay,
                    onDateSelected = onDateSelected,
                    earliestDate = earliestDate,
                    enabled = !isDisabled,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MaterialTheme.spacing.pageHorizontal)
                            .padding(top = MaterialTheme.spacing.pageTop),
                )
            }

            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(scrollState)
                        .padding(
                            top = MaterialTheme.spacing.pageSectionGapSmall,
                            bottom = MaterialTheme.spacing.pageBottom,
                        ),
            ) {
                ReorderableCardGrid(
                    cardConfigurations = CardConfigurationsList(uiState.vitalsCardConfigurations),
                    cardDataMap = vitalsCardDataMap,
                    isEditing = uiState.isManagingVitalsCards,
                    onCardRemove = { cardId ->
                        onToggleVitalsCardVisibility(cardId, false)
                    },
                    onCardReorder = onReorderVitalsCards,
                    modifier = Modifier.padding(horizontal = MaterialTheme.spacing.pageHorizontal),
                )

                Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapLarge))

                // Time Range selection
                SectionHeader(
                    title = stringResource(R.string.label_physiological_trends),
                    enabled = !uiState.isLoading,
                )
                Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapSmall))
                TimeRangeSelector(
                    selectedRange = uiState.selectedRange,
                    onRangeSelected = onRangeSelected,
                    enabled = !uiState.isLoading,
                )

                Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapSmall))

                VitalsTrendSection(
                    chartInputs = uiState.chartInputs(),
                    chartConfigurations = uiState.vitalsChartConfigurations,
                    isEditing = uiState.isManagingVitalsCharts,
                    onChartHide = { chartId -> onToggleChartVisibility(chartId, false) },
                    onChartReorder = onReorderVitalsCharts,
                    chartScrollState = chartScrollState,
                    chartZoomState = chartZoomState,
                    parentScrollInProgress = { scrollState.isScrollInProgress },
                )

                Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGap))

                StatusLegend()

                if (!uiState.isManagingVitalsLayout) {
                    CustomizeButton(
                        onClick = onToggleVitalsManagement,
                        modifier = Modifier.padding(horizontal = MaterialTheme.spacing.pageHorizontal),
                    )
                }
            }
        }

        EditModeToolbar(
            isVisible = uiState.isManagingVitalsLayout,
            onDoneClick = onToggleVitalsManagement,
            onCancelClick = onCancelVitalsManagement,
            onManageClick = onManageClick ?: manageState.openManage,
            modifier = Modifier.align(Alignment.BottomCenter).padding(MaterialTheme.spacing.pageHorizontal),
        )
    }
}
