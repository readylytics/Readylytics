package app.readylytics.health.feature.workouts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.workouts.FatigueCurveRange
import app.readylytics.health.core.ui.components.ConnectedChoiceRow
import app.readylytics.health.core.ui.components.MetricTooltip
import app.readylytics.health.core.ui.components.SectionHeader

@Composable
fun ResidualFatigueSection(
    uiState: WorkoutsUiState,
    onRangeSelected: (FatigueCurveRange) -> Unit,
    parentScrollInProgress: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapSmall))
        SectionHeader(
            title = stringResource(R.string.chart_residual_fatigue_curve_title),
            enabled = !uiState.isLoading,
            trailingContent = {
                MetricTooltip(
                    description = stringResource(R.string.chart_residual_fatigue_curve_description),
                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapSmall))
        ConnectedChoiceRow(
            options = FatigueCurveRange.entries,
            selected = uiState.selectedFatigueRange,
            onSelected = onRangeSelected,
            label = { stringResource(it.labelResId) },
            enabled = !uiState.isLoading,
            modifier = Modifier.padding(horizontal = MaterialTheme.spacing.pageHorizontal),
        )
        Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapSmall))
        ResidualFatigueCurveChart(
            points = uiState.residualFatigueCurve,
            range = uiState.selectedFatigueRange,
            zoneId = uiState.zoneId,
            isLoading = uiState.isLoading,
            parentScrollInProgress = parentScrollInProgress,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MaterialTheme.spacing.pageHorizontal),
        )
    }
}
