package app.readylytics.health.feature.vitals.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.ui.common.SkeletonCard
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.components.SectionHeader
import app.readylytics.health.core.ui.components.TimeRangeSelector
import app.readylytics.health.core.ui.components.TrendCard
import app.readylytics.health.core.ui.R as CoreUiR

private val CHART_SKELETON_HEIGHT = 250.dp

/** Page margins and vertical gap of the metric card at the top of a detail screen. */
@Composable
internal fun Modifier.detailCardPadding(): Modifier =
    fillMaxWidth().padding(
        horizontal = MaterialTheme.spacing.pageHorizontal,
        vertical = MaterialTheme.spacing.pageSectionGapSmall,
    )

/** Two or more metric cards side by side at the top of a detail screen. */
@Composable
internal fun DetailCardRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.detailCardPadding(),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        content = content,
    )
}

/** "Trends" header, range choice and trend card; the card is a skeleton while loading. */
@Composable
internal fun DetailTrendSection(
    chartTitle: String,
    selectedRange: TimeRange,
    onRangeSelected: (TimeRange) -> Unit,
    isLoading: Boolean,
    chart: @Composable () -> Unit,
) {
    val cardModifier = Modifier.padding(horizontal = MaterialTheme.spacing.pageHorizontal)
    Column {
        SectionHeader(title = stringResource(CoreUiR.string.label_trends))
        Spacer(Modifier.height(MaterialTheme.spacing.small))
        TimeRangeSelector(
            selectedRange = selectedRange,
            onRangeSelected = onRangeSelected,
            enabled = !isLoading,
        )
        Spacer(Modifier.height(MaterialTheme.spacing.small))
        if (isLoading) {
            SkeletonCard(height = CHART_SKELETON_HEIGHT, modifier = cardModifier)
        } else {
            TrendCard(title = chartTitle, modifier = cardModifier, content = chart)
        }
    }
}
