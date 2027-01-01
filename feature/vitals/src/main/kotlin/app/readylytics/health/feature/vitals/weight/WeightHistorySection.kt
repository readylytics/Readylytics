package app.readylytics.health.feature.vitals.weight

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import app.readylytics.health.core.designsystem.FitDashboardTheme
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.data.preferences.UnitSystem
import app.readylytics.health.core.model.domain.model.BmiCategory
import app.readylytics.health.core.model.domain.model.BmiStatus
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.model.domain.model.toMetricStatus
import app.readylytics.health.core.ui.common.LocalScoringZone
import app.readylytics.health.core.ui.common.WeightHistoryItem
import app.readylytics.health.core.ui.components.HistoryCardLayout
import app.readylytics.health.core.ui.components.PaginationControls
import app.readylytics.health.core.ui.components.SectionHeader
import app.readylytics.health.feature.vitals.R
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import app.readylytics.health.core.ui.R as CoreUiR

@Composable
fun WeightHistorySection(
    items: List<WeightHistoryItem>,
    currentPage: Int,
    totalPages: Int,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        SectionHeader(title = stringResource(CoreUiR.string.label_history))
        items.forEach { item ->
            WeightHistoryCard(
                item = item,
                modifier =
                    Modifier.padding(
                        horizontal = MaterialTheme.spacing.medium,
                        vertical = MaterialTheme.spacing.extraSmall,
                    ),
            )
        }
        PaginationControls(
            currentPage = currentPage,
            totalPages = totalPages,
            onPreviousPage = onPreviousPage,
            onNextPage = onNextPage,
        )
    }
}

@Composable
fun WeightHistoryCard(
    item: WeightHistoryItem,
    modifier: Modifier = Modifier,
) {
    val zone = LocalScoringZone.current
    val dateStr =
        remember(item.timestampMs, zone) {
            val fmt = DateTimeFormatter.ofPattern("dd.MM", Locale.getDefault())
            Instant
                .ofEpochMilli(item.timestampMs)
                .atZone(zone)
                .toLocalDate()
                .format(fmt)
        }

    val unitLabel = if (item.unitSystem == UnitSystem.METRIC) "kg" else "lbs"
    val weightStr = "%.1f".format(item.weightDisplay)
    val subtitle =
        item.deltaDisplay?.let { delta ->
            val deltaStr = "%+.1f".format(delta)
            stringResource(R.string.weight_history_subtitle_with_delta, weightStr, unitLabel, deltaStr)
        } ?: stringResource(R.string.weight_history_subtitle_no_delta, weightStr, unitLabel)

    // BmiCategory (not BmiStatus) drives the label: BmiStatus.Warning is shared by both
    // UNDERWEIGHT and OVERWEIGHT (see BodyCompositionAssessment), so status alone cannot tell
    // them apart. bmiStatus still drives the pill's color via pillStatus below.
    val pillLabelRes =
        when (item.bmiCategory) {
            BmiCategory.UNDERWEIGHT -> R.string.weight_status_underweight
            BmiCategory.HEALTHY_WEIGHT -> R.string.weight_status_healthy_weight
            BmiCategory.OVERWEIGHT -> R.string.weight_status_overweight
            BmiCategory.OBESITY -> R.string.weight_status_obesity
            null -> R.string.weight_status_calibrating
        }
    val pillStatus = item.bmiStatus?.toMetricStatus() ?: MetricStatus.CALIBRATING

    HistoryCardLayout(
        title = stringResource(R.string.weight_history_title_format, dateStr),
        subtitle = subtitle,
        pillLabel = stringResource(pillLabelRes),
        pillStatus = pillStatus,
        modifier = modifier,
    )
}

@Preview(showBackground = true)
@Composable
internal fun WeightHistoryCardPreview() {
    FitDashboardTheme {
        Column {
            WeightHistoryCard(
                item =
                    WeightHistoryItem(
                        timestampMs = System.currentTimeMillis(),
                        weightDisplay = 78.5f,
                        deltaDisplay = -0.4f,
                        unitSystem = UnitSystem.METRIC,
                        bmiStatus = BmiStatus.Optimal,
                        bmiCategory = BmiCategory.HEALTHY_WEIGHT,
                    ),
                modifier =
                    Modifier.padding(
                        horizontal = MaterialTheme.spacing.medium,
                        vertical = MaterialTheme.spacing.extraSmall,
                    ),
            )
            WeightHistoryCard(
                item =
                    WeightHistoryItem(
                        timestampMs = System.currentTimeMillis(),
                        weightDisplay = 92.1f,
                        deltaDisplay = 0.6f,
                        unitSystem = UnitSystem.METRIC,
                        bmiStatus = BmiStatus.Warning,
                        bmiCategory = BmiCategory.OVERWEIGHT,
                    ),
                modifier =
                    Modifier.padding(
                        horizontal = MaterialTheme.spacing.medium,
                        vertical = MaterialTheme.spacing.extraSmall,
                    ),
            )
            WeightHistoryCard(
                item =
                    WeightHistoryItem(
                        timestampMs = System.currentTimeMillis(),
                        weightDisplay = 65.0f,
                        deltaDisplay = null,
                        unitSystem = UnitSystem.METRIC,
                        bmiStatus = null,
                    ),
                modifier =
                    Modifier.padding(
                        horizontal = MaterialTheme.spacing.medium,
                        vertical = MaterialTheme.spacing.extraSmall,
                    ),
            )
        }
    }
}
