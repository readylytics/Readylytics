package app.readylytics.health.feature.dashboard

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.components.CustomizeButton
import app.readylytics.health.core.ui.components.EditModeToolbar
import app.readylytics.health.core.ui.components.StatusLegend
import app.readylytics.health.core.ui.dashboard.DateSwitcher
import java.time.LocalDate

@Composable
fun DashboardEditModeToolbar(
    isVisible: Boolean,
    onDoneClick: () -> Unit,
    onCancelClick: () -> Unit,
    onManageClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EditModeToolbar(
        isVisible = isVisible,
        onDoneClick = onDoneClick,
        onCancelClick = onCancelClick,
        onManageClick = onManageClick,
        modifier = modifier.then(buildEditModeToolbarModifier()),
    )
}

fun LazyListScope.dashboardCardContentItems(
    uiState: DashboardUiState,
    navigationCallbacks: DashboardNavigationCallbacks,
    actions: DashboardActions,
    earliestDate: LocalDate?,
    insightsCard: InsightsCardSlot,
) {
    val today = uiState.today
    val summary = uiState.summary

    item(key = "date_switcher") {
        DateSwitcherSection(
            selectedDate = uiState.selectedDate,
            onPreviousDay = actions.onPreviousDay,
            onNextDay = actions.onNextDay,
            today = today,
            onDateSelected = actions.onDateSelected,
            earliestDate = earliestDate,
        )
    }

    item(key = "date_switcher_spacer") {
        Spacer(modifier = Modifier.height(MaterialTheme.spacing.pageSectionGap))
    }

    if (summary == null && !uiState.isComputingMetrics && (uiState.selectedDate < today)) {
        item(key = "no_data_placeholder") {
            NoDataPlaceholder()
        }
    } else {
        item(key = "metric_grid") {
            // Memoize the card data map so it is only rebuilt when a field the cards
            // actually render changes. Keying on the single DashboardCardInputs holder
            // (instead of a multi-key vararg) avoids an Any?[] allocation per
            // recomposition while still excluding the high-frequency sync fields
            // (isRefreshing/recalcProgress) that previously forced ReorderableCardGrid
            // and every child card to recompose each frame during a resync.
            MetricGridSection(
                uiState = uiState,
                navigationCallbacks = navigationCallbacks,
                actions = actions,
                insightsCard = insightsCard,
            )
        }
    }

    item(key = "spacer_bottom") { Spacer(modifier = Modifier.height(MaterialTheme.spacing.pageSectionGap)) }

    item(key = "status_legend") {
        StatusLegendSection()
    }

    if (!uiState.isManagingCards) {
        item(key = "customize_button") {
            CustomizeButton(
                onClick = actions.onToggleCardManagement,
                modifier = Modifier.padding(horizontal = MaterialTheme.spacing.pageHorizontal),
            )
        }
    }
}

@Composable
internal fun DateSwitcherSection(
    selectedDate: LocalDate,
    onPreviousDay: () -> Unit,
    onNextDay: () -> Unit,
    today: LocalDate,
    onDateSelected: (LocalDate) -> Unit,
    earliestDate: LocalDate?,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = MaterialTheme.spacing.pageHorizontal),
    ) {
        DateSwitcher(
            selectedDate = selectedDate,
            onPreviousDay = onPreviousDay,
            onNextDay = onNextDay,
            today = today,
            onDateSelected = onDateSelected,
            earliestDate = earliestDate,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun StatusLegendSection() {
    StatusLegend()
}

@Composable
internal fun NoDataPlaceholder() {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = MaterialTheme.spacing.doubleExtraLarge),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(app.readylytics.health.core.ui.R.string.dashboard_no_data),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun buildEditModeToolbarModifier(): Modifier = Modifier.padding(MaterialTheme.spacing.pageHorizontal)

@Composable
internal fun buildLazyColumnPadding(): PaddingValues =
    PaddingValues(
        top = MaterialTheme.spacing.pageTop,
        bottom = MaterialTheme.spacing.pageBottom,
    )
