package app.readylytics.health.feature.vitals.bloodpressure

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
import app.readylytics.health.core.model.domain.model.BloodPressureStatus
import app.readylytics.health.core.model.domain.model.toMetricStatus
import app.readylytics.health.core.ui.common.BloodPressureHistoryItem
import app.readylytics.health.core.ui.common.LocalScoringZone
import app.readylytics.health.core.ui.components.HistoryCardLayout
import app.readylytics.health.core.ui.components.PaginationControls
import app.readylytics.health.core.ui.components.SectionHeader
import app.readylytics.health.feature.vitals.R
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import app.readylytics.health.core.ui.R as CoreUiR

@Composable
fun BloodPressureHistorySection(
    items: List<BloodPressureHistoryItem>,
    currentPage: Int,
    totalPages: Int,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        SectionHeader(title = stringResource(CoreUiR.string.label_history))
        items.forEach { item ->
            BloodPressureHistoryCard(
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
fun BloodPressureHistoryCard(
    item: BloodPressureHistoryItem,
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

    val pillLabelRes =
        when (item.status) {
            BloodPressureStatus.Optimal -> R.string.bp_status_normal
            BloodPressureStatus.Neutral -> R.string.bp_status_elevated
            BloodPressureStatus.HypertensionStage1 -> R.string.bp_status_stage1
            BloodPressureStatus.HypertensionStage2 -> R.string.bp_status_stage2
        }

    HistoryCardLayout(
        title = stringResource(R.string.bp_history_title_format, dateStr),
        subtitle = stringResource(R.string.bp_history_subtitle_format, item.systolic, item.diastolic),
        pillLabel = stringResource(pillLabelRes),
        pillStatus = item.status.toMetricStatus(),
        modifier = modifier,
    )
}

@Preview(showBackground = true)
@Composable
internal fun BloodPressureHistoryCardPreview() {
    FitDashboardTheme {
        Column {
            BloodPressureHistoryCard(
                item =
                    BloodPressureHistoryItem(
                        timestampMs = System.currentTimeMillis(),
                        systolic = 115,
                        diastolic = 75,
                        status = BloodPressureStatus.Optimal,
                    ),
                modifier =
                    Modifier.padding(
                        horizontal = MaterialTheme.spacing.medium,
                        vertical = MaterialTheme.spacing.extraSmall,
                    ),
            )
            BloodPressureHistoryCard(
                item =
                    BloodPressureHistoryItem(
                        timestampMs = System.currentTimeMillis(),
                        systolic = 125,
                        diastolic = 78,
                        status = BloodPressureStatus.Neutral,
                    ),
                modifier =
                    Modifier.padding(
                        horizontal = MaterialTheme.spacing.medium,
                        vertical = MaterialTheme.spacing.extraSmall,
                    ),
            )
            BloodPressureHistoryCard(
                item =
                    BloodPressureHistoryItem(
                        timestampMs = System.currentTimeMillis(),
                        systolic = 134,
                        diastolic = 86,
                        status = BloodPressureStatus.HypertensionStage1,
                    ),
                modifier =
                    Modifier.padding(
                        horizontal = MaterialTheme.spacing.medium,
                        vertical = MaterialTheme.spacing.extraSmall,
                    ),
            )
            BloodPressureHistoryCard(
                item =
                    BloodPressureHistoryItem(
                        timestampMs = System.currentTimeMillis(),
                        systolic = 150,
                        diastolic = 96,
                        status = BloodPressureStatus.HypertensionStage2,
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
