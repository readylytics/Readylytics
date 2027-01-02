package app.readylytics.health.feature.vitals.heartrate

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.util.toMidnightEpochMilli
import app.readylytics.health.core.ui.common.LocalScoringZone
import app.readylytics.health.core.ui.common.MetricCardSkeleton
import app.readylytics.health.core.ui.common.SkeletonCard
import app.readylytics.health.core.ui.components.NeutralCard
import app.readylytics.health.core.ui.components.ScrollingDetailScaffold
import app.readylytics.health.core.ui.components.SectionHeader
import app.readylytics.health.core.ui.components.ValueWithUnit
import app.readylytics.health.core.ui.components.hrZoneColor
import app.readylytics.health.feature.vitals.R
import app.readylytics.health.feature.vitals.common.formatDurationToMinutes
import app.readylytics.health.core.ui.R as CoreUiR

private val STAT_CARD_SKELETON_HEIGHT = 80.dp

@Composable
fun HeartRateDetailRoute(
    onBack: () -> Unit,
    viewModel: HeartRateDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    HeartRateDetailScreen(
        uiState = uiState,
        onBack = onBack,
    )
}

@Composable
fun HeartRateDetailScreen(
    uiState: HeartRateDetailUiState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScrollingDetailScaffold(
        title = stringResource(CoreUiR.string.heart_rate_title),
        onBack = onBack,
        modifier = modifier,
    ) {
        HrStatsRow(uiState)

        Spacer(Modifier.height(MaterialTheme.spacing.small))
        SectionHeader(title = stringResource(CoreUiR.string.label_timeline))
        Spacer(Modifier.height(MaterialTheme.spacing.extraSmall))
        HrTimelineSection(uiState)

        Spacer(Modifier.height(MaterialTheme.spacing.small))
        SectionHeader(title = stringResource(CoreUiR.string.label_zone_breakdown))
        Spacer(Modifier.height(MaterialTheme.spacing.extraSmall))
        HrZoneBreakdownCard(uiState)

        Spacer(Modifier.height(MaterialTheme.spacing.pageSectionGapLarge))
    }
}

@Composable
private fun HrStatsRow(uiState: HeartRateDetailUiState) {
    val hasStats = uiState.minBpm != null && uiState.maxBpm != null
    if (!uiState.isLoading && !hasStats) return
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(horizontal = MaterialTheme.spacing.pageHorizontal),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.pageSectionGapSmall),
    ) {
        if (uiState.isLoading) {
            repeat(3) { MetricCardSkeleton(modifier = Modifier.weight(1f), height = STAT_CARD_SKELETON_HEIGHT) }
        } else {
            val cardModifier = Modifier.weight(1f).fillMaxHeight()
            HrStatCard(stringResource(CoreUiR.string.label_min), uiState.minBpm, cardModifier)
            HrStatCard(stringResource(CoreUiR.string.label_max), uiState.maxBpm, cardModifier)
            HrStatCard(stringResource(CoreUiR.string.label_avg), uiState.avgBpm, cardModifier)
        }
    }
}

@Composable
private fun HrTimelineSection(uiState: HeartRateDetailUiState) {
    val sectionModifier = Modifier.padding(horizontal = MaterialTheme.spacing.pageHorizontal)
    if (uiState.isLoading) {
        SkeletonCard(height = 300.dp, modifier = sectionModifier)
        return
    }
    val zone = LocalScoringZone.current
    val dayStartMs = remember(uiState.selectedDate, zone) { uiState.selectedDate.toMidnightEpochMilli(zone) }
    val dayEndMs = remember(uiState.selectedDate, zone) { uiState.selectedDate.plusDays(1).toMidnightEpochMilli(zone) }
    NeutralCard(modifier = sectionModifier.fillMaxWidth()) {
        HrTimelineChart(
            samples = uiState.samples,
            dayStartMs = dayStartMs,
            dayEndMs = dayEndMs,
            zoneId = zone,
            zoneBounds =
                HrZoneBounds(
                    zone1MinBpm = uiState.zone1MinBpm,
                    zone1MaxBpm = uiState.zone1MaxBpm,
                    zone2MaxBpm = uiState.zone2MaxBpm,
                    zone3MaxBpm = uiState.zone3MaxBpm,
                    zone4MaxBpm = uiState.zone4MaxBpm,
                ),
            resolution = uiState.resolution,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(MaterialTheme.spacing.smallMedium),
        )
    }
}

@Composable
private fun HrZoneBreakdownCard(uiState: HeartRateDetailUiState) {
    NeutralCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = MaterialTheme.spacing.pageHorizontal),
    ) {
        Column(
            modifier = Modifier.padding(MaterialTheme.spacing.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        ) {
            if (uiState.zoneTotals.isEmpty()) {
                Text(
                    text = stringResource(CoreUiR.string.dashboard_no_data),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                zoneRanges(uiState).forEachIndexed { zone, range ->
                    ZoneRow(
                        zoneNumber = zone,
                        label = stringResource(CoreUiR.string.hr_zone_n, zone),
                        range = range,
                        total = uiState.zoneTotals[zone],
                    )
                }
            }
        }
    }
}

/** BPM range texts of zones 0 to 5, in order. */
@Composable
private fun zoneRanges(uiState: HeartRateDetailUiState): List<String> =
    listOf(
        stringResource(R.string.hr_zone_0_range, uiState.zone1MinBpm),
        stringResource(R.string.hr_zone_inner_range, uiState.zone1MinBpm, uiState.zone1MaxBpm),
        stringResource(R.string.hr_zone_inner_range, uiState.zone1MaxBpm + 1, uiState.zone2MaxBpm),
        stringResource(R.string.hr_zone_inner_range, uiState.zone2MaxBpm + 1, uiState.zone3MaxBpm),
        stringResource(R.string.hr_zone_inner_range, uiState.zone3MaxBpm + 1, uiState.zone4MaxBpm),
        stringResource(R.string.hr_zone_above_range, uiState.zone4MaxBpm),
    )

@Composable
private fun HrStatCard(
    label: String,
    bpm: Int?,
    modifier: Modifier = Modifier,
) {
    NeutralCard(modifier = modifier.semantics(mergeDescendants = true) {}) {
        Column(modifier = Modifier.padding(MaterialTheme.spacing.smallMedium)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ValueWithUnit(
                value = bpm?.toString() ?: stringResource(CoreUiR.string.metric_value_unavailable),
                unit = stringResource(CoreUiR.string.unit_bpm),
                valueStyle = MaterialTheme.typography.headlineMediumEmphasized,
            )
        }
    }
}

@Composable
private fun ZoneRow(
    zoneNumber: Int,
    label: String,
    range: String,
    total: ZoneTotal?,
) {
    val zoneColorValue = hrZoneColor(zoneNumber)
    val minutes = total?.let { formatDurationToMinutes(it.durationMs) } ?: 0

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(12.dp)
                    .background(color = zoneColorValue, shape = CircleShape),
        )
        Spacer(Modifier.width(MaterialTheme.spacing.small))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(
                range,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (total != null) {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "${minutes}m",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    total.formattedPercent,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Text(
                "—",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
